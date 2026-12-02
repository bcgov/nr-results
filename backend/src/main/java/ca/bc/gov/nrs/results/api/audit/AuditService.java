package ca.bc.gov.nrs.results.api.audit;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The RESULTS audit trail, written by Java (docs/migration-plan.md D10). It
 * replaces {@code RESULTS_AUDIT} + {@code RESULTS_GLOBALS} + the 25
 * {@code RESULTS_*_AR_IUD_TRG} audit triggers. With no Java code touching
 * RESULTS_GLOBALS, those triggers stay silent, so nothing is written twice.
 *
 * <p>Usage, inside a transaction, wherever a legacy routine called
 * INSERT_AUDIT_EVENT:
 * <pre>
 *   audit.startEvent(AuditEventRequest.forOpening(id, "UPD", "Opening/related details were modified.", user));
 *   Map old = dao.lockRow(...);  dao.update(...);  Map new = dao.readRow(...);
 *   audit.record("OPENING", "U", old, new);
 * </pre>
 * Every DML the legacy triggers audited must be followed by {@link #record}.
 * {@link #record} is a no-op when no event is active, exactly as the triggers
 * did with auditing off, so DAOs can call it unconditionally.
 */
@Service
public class AuditService {

  /** Legacy CONVERT_TO_CHAR_TRUNC_TIME(d,'RRRRMMDD'), evaluated by Oracle on both sides. */
  static final String TRUNC_TIME_TEXT =
      "CASE WHEN TRUNC(%1$s) = %1$s THEN TO_CHAR(%1$s,'RRRRMMDD') ELSE TO_CHAR(%1$s,'RRRRMMDD HH:MI:SS AM') END";

  static final Set<String> SAME_DAY_REUSE = Set.of("UPD", "VAR", "MIN", "COR", "MIL", "SPA", "197");

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditRules rules;

  public AuditService(
      NamedParameterJdbcTemplate jdbc,
      @Value("${results.audit.legacy-nls-date-format:dd-MMM-yy}") String legacyNlsDateFormat) {
    this.jdbc = jdbc;
    this.rules = new AuditRules(legacyNlsDateFormat);
  }

  /** The event active in the current transaction, or null (auditing off). */
  public AuditContext current() {
    return (AuditContext) TransactionSynchronizationManager.getResource(this);
  }

  /**
   * {@code RESULTS_AUDIT.INSERT_AUDIT_EVENT}: reuse or create the event, then
   * make it the active one for the rest of the transaction (legacy: set
   * RESULTS_GLOBALS, which turned auditing on).
   */
  public AuditContext startEvent(AuditEventRequest r) {
    requireTransaction();
    String openingStatus = r.openingStatus();
    if (r.openingId() != null && openingStatus == null) {
      openingStatus = lookupStatus("SELECT opening_status_code FROM the.opening WHERE opening_id = :id",
          r.openingId(), r.actionCode());
    }
    String regimeStatus = r.regimeStatus();
    if (r.standardsRegimeId() != null && regimeStatus == null) {
      regimeStatus = lookupStatus("SELECT standards_regime_status_code FROM the.standards_regime"
          + " WHERE standards_regime_id = :id", r.standardsRegimeId(), r.actionCode());
    }

    Long eventId = r.forceEventCreate() ? null : reusableEvent(r);
    if (eventId == null) {
      eventId = jdbc.getJdbcTemplate().queryForObject("SELECT the.rae_seq.NEXTVAL FROM dual", Long.class);
      jdbc.update("INSERT INTO the.results_audit_event (results_audit_event_id, standards_regime_id,"
              + " silviculture_project_id, opening_id, opening_amendment_number, results_audit_action_code,"
              + " action_date, email_sent_ind, user_id, xml_submission_id, description, entry_userid, entry_timestamp)"
              + " VALUES (:id, :regime, :project, :opening, :amd, :action, SYSDATE, :email, :userId, :xml, :descr,"
              + " :entryUser, SYSDATE)",
          new MapSqlParameterSource("id", eventId)
              .addValue("regime", r.standardsRegimeId())
              .addValue("project", r.silvicultureProjectId())
              .addValue("opening", r.openingId())
              .addValue("amd", r.amendmentNumber())
              .addValue("action", r.actionCode())
              .addValue("email", r.emailSentInd())
              .addValue("userId", r.userId())
              .addValue("xml", r.xmlSubmissionId())
              .addValue("descr", r.description())
              .addValue("entryUser", r.updateUserId()));
    }
    AuditContext ctx = new AuditContext(eventId, r.openingId(), r.standardsRegimeId(), r.amendmentNumber(),
        openingStatus, regimeStatus, r.updateUserId());
    bind(ctx);
    return ctx;
  }

  /** Legacy {@code RESET_ALL; SET_AUDITING_ENABLED_IND('N')}: stop auditing for the rest of the transaction. */
  public void stop() {
    if (TransactionSynchronizationManager.hasResource(this)) {
      TransactionSynchronizationManager.unbindResource(this);
    }
  }

  /**
   * Legacy {@code RESULTS_AUDIT.PRESERVE_AUDIT_SETTINGS}: the event currently
   * in force (or null), to hand back to {@link #recover} after a nested event.
   */
  public AuditContext preserve() {
    return current();
  }

  /**
   * Legacy {@code RESULTS_AUDIT.RECOVER_PREV_AUDIT_SETTINGS}: end any nested
   * event and make {@code saved} (from {@link #preserve}) current again; null
   * leaves auditing stopped.
   */
  public void recover(AuditContext saved) {
    stop();
    if (saved != null) {
      requireTransaction();
      bind(saved);
    }
  }

  /**
   * What the audit trigger on {@code table} did for this row change:
   * {@code op} I (oldRow null), U, or D (newRow null). Rows are full rows,
   * column name (upper case) to value, read before and after the DML.
   */
  public void record(String table, String op, Map<String, Object> oldRow, Map<String, Object> newRow) {
    AuditContext ctx = current();
    AuditTables.Def def = AuditTables.DEFS.get(table);
    if (def == null) throw new IllegalArgumentException("Not an audited table: " + table);
    if (ctx == null || !def.gate().open(ctx)) return;
    // Triggers computed the identifier before testing columns, so a failing
    // lookup failed the DML even when nothing changed. Same order here.
    String identifier = def.identifier().of(op, oldRow, newRow, ctx, jdbc);
    for (String[] c : rules.changes(table, op, oldRow, newRow)) {
      insertDetail(ctx, new AuditDetail(table, c[0], identifier, c[1], c[2]));
    }
  }

  /** {@code RESULTS_AUDIT.INSERT_AUDIT_DETAIL}, for the explicit details some routines write. */
  public void insertDetail(AuditContext ctx, AuditDetail d) {
    jdbc.update("INSERT INTO the.results_audit_detail (results_audit_detail_id, results_audit_event_id,"
            + " business_identifier, table_name, column_name, old_value, new_value, entry_userid, entry_timestamp)"
            + " VALUES (the.rad_seq.NEXTVAL, :event, :bid, :tbl, :col, :old, :new, :userId, SYSDATE)",
        new MapSqlParameterSource("event", ctx.eventId())
            .addValue("bid", d.businessIdentifier())
            .addValue("tbl", d.tableName())
            .addValue("col", d.columnName())
            .addValue("old", d.oldValue())
            .addValue("new", d.newValue())
            .addValue("userId", ctx.userId()));
  }

  /**
   * {@code RESULTS_AUDIT.AUDIT_REGIME_CHANGE}: when the standards regime of a
   * standards unit changes, a 'Standard was changed' event plus a synthetic
   * STOCKING_STANDARD_UNIT / STANDARDS_REGIME_ID detail.
   */
  public void auditRegimeChange(long openingId, Long newRegimeId, Long oldRegimeId, String actionCode,
      Long xmlSubmissionId, String emailSentInd, String updateUserId, boolean stopAfter) {
    if (java.util.Objects.equals(newRegimeId, oldRegimeId)) return;
    AuditContext ctx = startEvent(new AuditEventRequest(openingId, newRegimeId, null, actionCode,
        "Standard was changed", emailSentInd, null, xmlSubmissionId, null, null, null, false, updateUserId));
    insertDetail(ctx, new AuditDetail("STOCKING_STANDARD_UNIT", "STANDARDS_REGIME_ID", "Regime changed.",
        oldRegimeId == null ? null : oldRegimeId.toString(), newRegimeId == null ? null : newRegimeId.toString()));
    if (stopAfter) stop();
  }

  /** {@code RESULTS_AUDIT.AUDIT_FRPA197_REGIME_CHANGE}: event only; no detail row. */
  public void auditFrpa197RegimeChange(long openingId, Long newRegimeId, Long oldRegimeId, String actionCode,
      Long xmlSubmissionId, String emailSentInd, String updateUserId, boolean stopAfter) {
    if (java.util.Objects.equals(newRegimeId, oldRegimeId)) return;
    startEvent(new AuditEventRequest(openingId, newRegimeId, null, actionCode,
        "Standard was changed to FRPA 197", emailSentInd, null, xmlSubmissionId, null, null, null, false,
        updateUserId));
    if (stopAfter) stop();
  }

  /** {@code RESULTS_AUDIT.DELETE_EMPTY_EVENT}. */
  public void deleteEmptyEvent(long eventId) {
    jdbc.update("DELETE FROM the.results_audit_event rae WHERE rae.results_audit_event_id = :id"
            + " AND NOT EXISTS (SELECT 1 FROM the.results_audit_detail d"
            + " WHERE d.results_audit_event_id = rae.results_audit_event_id)",
        new MapSqlParameterSource("id", eventId));
  }

  /** {@code RESULTS_AUDIT.SET_EMAIL_SENT_IND}. */
  public void setEmailSentInd(long eventId, String emailSentInd, String userId) {
    jdbc.update("UPDATE the.results_audit_event SET email_sent_ind = :ind, user_id = :userId"
            + " WHERE results_audit_event_id = :id",
        new MapSqlParameterSource("ind", emailSentInd).addValue("userId", userId).addValue("id", eventId));
  }

  // ── internals ────────────────────────────────────────────────────────

  private Long reusableEvent(AuditEventRequest r) {
    String action = r.actionCode();
    if ("AMD".equals(action)) {
      if (r.openingId() == null) return null;
      return jdbc.queryForObject("SELECT MAX(results_audit_event_id) FROM the.results_audit_event a"
              + " WHERE results_audit_action_code = 'AMD' AND opening_id = :opening"
              + " AND NOT EXISTS (SELECT 1 FROM the.results_audit_event b WHERE b.opening_id = a.opening_id"
              + " AND b.action_date > a.action_date AND b.results_audit_action_code IN ('SUB','REJ','DEL','APP'))",
          new MapSqlParameterSource("opening", r.openingId()), Long.class);
    }
    if ("COR".equals(action)) {
      if (r.openingId() == null) return null;
      return jdbc.queryForObject("SELECT MAX(results_audit_event_id) FROM the.results_audit_event rae"
              + " WHERE results_audit_action_code = 'COR' AND opening_id = :opening AND "
              + String.format(TRUNC_TIME_TEXT, "rae.action_date") + " = " + String.format(TRUNC_TIME_TEXT, "SYSDATE"),
          new MapSqlParameterSource("opening", r.openingId()), Long.class);
    }
    if (SAME_DAY_REUSE.contains(action)) {
      String keyCol;
      Long key;
      if (r.openingId() != null) {
        keyCol = "opening_id";
        key = r.openingId();
      } else if (r.silvicultureProjectId() != null) {
        keyCol = "silviculture_project_id";
        key = r.silvicultureProjectId();
      } else {
        return null;
      }
      // Latest event of ANY action for the opening/project, reused only if it has
      // this action and the same truncated-time text as SYSDATE: in practice the
      // same second (D11: production behaviour, not the once-per-day intent).
      List<Long> ids = jdbc.queryForList("SELECT results_audit_event_id FROM the.results_audit_event"
              + " WHERE " + String.format(TRUNC_TIME_TEXT, "action_date") + " = " + String.format(TRUNC_TIME_TEXT, "SYSDATE")
              + " AND results_audit_action_code = :action AND " + keyCol + " = :key"
              + " AND results_audit_event_id = (SELECT MAX(results_audit_event_id) FROM the.results_audit_event"
              + " WHERE " + keyCol + " = :key)",
          new MapSqlParameterSource("action", action).addValue("key", key), Long.class);
      return ids.isEmpty() ? null : ids.get(0);
    }
    return null;
  }

  private String lookupStatus(String sql, long id, String actionCode) {
    List<String> v = jdbc.queryForList(sql, new MapSqlParameterSource("id", id), String.class);
    if (v.isEmpty()) {
      // Legacy re-raised NO_DATA_FOUND except for 'ES' (key pre-generated for an electronic submission).
      if ("ES".equals(actionCode)) return null;
      throw new IllegalStateException("Audit event for a missing row (legacy NO_DATA_FOUND), id " + id);
    }
    return v.get(0);
  }

  private void bind(AuditContext ctx) {
    if (TransactionSynchronizationManager.hasResource(this)) {
      TransactionSynchronizationManager.unbindResource(this);
    } else {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCompletion(int status) {
          if (TransactionSynchronizationManager.hasResource(AuditService.this)) {
            TransactionSynchronizationManager.unbindResource(AuditService.this);
          }
        }
      });
    }
    TransactionSynchronizationManager.bindResource(this, ctx);
  }

  private static void requireTransaction() {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      throw new IllegalStateException("Audit events must be written inside a transaction (@Transactional).");
    }
  }
}
