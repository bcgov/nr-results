package ca.bc.gov.nrs.results.api.opening.milestone;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.comment.CommentDao;
import ca.bc.gov.nrs.results.api.opening.comment.CommentOwner;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Milestone declarations: the Java port of {@code RESULTS_MILESTONES.DECLARE_EDITS}, {@code DECLARE_SU_FG},
 * {@code UNDECLARE} and {@code INSERT_COMMENT} (nr-mof-db {@code PACKAGE_BODIES/V9.00869__RESULTS_MILESTONES.sql}
 * lines 61-235, 878-1044) and of the declaration write of {@code RESULTS_325_MILESTONES.CHANGE_ITEM}
 * ({@code V9.00819__RESULTS_325_MILESTONES.sql} lines 114-218). Spec: docs/legacy/plsql-catalog.md §2.8;
 * API summary: docs/milestones.md.
 *
 * <p>Every method joins the caller's transaction and writes under whatever audit event the caller made current,
 * as the legacy package did with {@code RESULTS_GLOBALS}; {@link #undeclare} starts its own events exactly as
 * legacy did. {@code REGEN_NO_REGEN_EDIT} is not here: 325 never reaches it, and 311/312 already have it
 * ({@code Su311MilestoneDao}, {@code Amd312Milestones}).
 *
 * <p>Differences from legacy, on purpose (register R7): a stale {@code STOCKING_MILESTONE} row in
 * {@link #declare} or {@link #undeclare} throws and rolls back (legacy UNDECLARE appended the key and carried on,
 * then the Java layer rolled back anyway).
 */
@Component
public class MilestoneDeclaration {

  static final String PKG = "RESULTS_MILESTONES";
  static final String PKG_325 = "RESULTS_325_MILESTONES";

  /** DECLARE_EDITS {@code cur_su}: the submitted SU id first (ESF temp table), else the stored one. */
  public static final String SU_FOR_MESSAGE =
      "SELECT standards_unit_id FROM (SELECT 1 src, t.standards_unit_id FROM the.results_accumu_standards_temp t"
          + " WHERE t.stocking_standard_unit_id = :ssu"
          + " UNION SELECT 2 src, su.standards_unit_id FROM the.stocking_standard_unit su"
          + " WHERE su.stocking_standard_unit_id = :ssu) ORDER BY 1";
  /** DECLARE_EDITS {@code chk_for_cov}: any forest cover of the opening (opening level, not SU level). */
  public static final String FOREST_COVER_COUNT =
      "SELECT COUNT(*) FROM the.forest_cover WHERE opening_id = :id";
  /** DECLARE_EDITS {@code cur_fg}: the SU's FG early due date, 0001-01-01 when NULL. */
  public static final String FG_DUE_EARLY =
      "SELECT NVL(due_early_date, TO_DATE('0001-01-01', 'YYYY-MM-DD')) FROM the.stocking_milestone"
          + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code IN ('FG')";
  public static final String MILESTONE_FOR_UPDATE =
      "SELECT * FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
          + " AND silv_milestone_type_code = :type FOR UPDATE";
  public static final String MILESTONE_ROW =
      "SELECT * FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
          + " AND silv_milestone_type_code = :type";
  /** CHANGE_ITEM's UPDATE ({@code :hasDate} = {@code P_DECLARED_DATE IS NOT NULL}). */
  public static final String DECLARE =
      "UPDATE the.stocking_milestone SET declared_date = :declared, declared_userid = :declaredUserid,"
          + " declare_ind = :declareInd,"
          + " declaration_submitted_date = CASE"
          + " WHEN :hasDate = 'Y' AND (declared_date IS NULL OR declaration_submitted_date IS NULL) THEN SYSDATE"
          + " WHEN :hasDate = 'N' THEN NULL ELSE declaration_submitted_date END,"
          + " update_timestamp = SYSDATE, extent_feasible_declared_ind = :ext, update_userid = :user,"
          + " revision_count = revision_count + 1"
          + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type"
          + " AND revision_count = :rc";
  /** UNDECLARE's UPDATE: declaration_submitted_date is kept (PT#38129). */
  public static final String UNDECLARE =
      "UPDATE the.stocking_milestone SET declared_date = NULL, declared_userid = NULL, declare_ind = 'N',"
          + " revision_count = revision_count + 1, update_timestamp = SYSDATE, update_userid = :user"
          + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type"
          + " AND revision_count = :rc";
  public static final String OPENING_STATUS = "SELECT opening_status_code FROM the.opening WHERE opening_id = :id";
  public static final String OPENING_FOR_UPDATE = "SELECT * FROM the.opening WHERE opening_id = :id FOR UPDATE";
  public static final String OPENING_ROW = "SELECT * FROM the.opening WHERE opening_id = :id";
  /** DECLARE_SU_FG / UNDECLARE: the opening's FG milestones without a declared date. */
  public static final String FG_UNDECLARED_COUNT =
      "SELECT COUNT(sm.stocking_standard_unit_id) FROM the.stocking_standard_unit ssu, the.stocking_milestone sm"
          + " WHERE sm.silv_milestone_type_code = 'FG' AND sm.declared_date IS NULL"
          + " AND sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id AND ssu.opening_id = :id";
  /** DECLARE_SU_FG: APP to FG; revision_count is not incremented (register R6, Keep). */
  public static final String OPENING_TO_FG =
      "UPDATE the.opening SET opening_status_code = 'FG', update_timestamp = SYSDATE, update_userid = :user"
          + " WHERE opening_id = :id";
  /** UNDECLARE: FG back to APP, revision + 1 (with the caller's revision check when it has one, R7). */
  public static final String OPENING_TO_APP =
      "UPDATE the.opening SET opening_status_code = 'APP', update_timestamp = SYSDATE, update_userid = :user,"
          + " revision_count = revision_count + 1 WHERE opening_id = :id";
  public static final String STANDARDS_UNIT_ID =
      "SELECT standards_unit_id FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = :ssu";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final LandStatusService landStatus;
  private final CommentDao comments;

  public MilestoneDeclaration(NamedParameterJdbcTemplate jdbc, AuditService audit, LandStatusService landStatus,
      CommentDao comments) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.landStatus = landStatus;
    this.comments = comments;
  }

  // ── DECLARE_EDITS ────────────────────────────────────────────────────

  /**
   * {@code DECLARE_EDITS}: the two declaration rules, in legacy order. A NULL declared date or a missing FG row
   * never fails rule 1 (a NULL due date is 0001-01-01).
   *
   * @param submittedForestCover ESF only: {@code SU_HAS_POLYGON(ssu) OR FOREST_COVER_SUBMITTED}; online callers
   *                             pass {@code false} (legacy's online branch tested only the stored forest cover)
   */
  public List<DeclareEdit> declareEdits(long openingId, long stockingStandardUnitId, String type,
      LocalDate declaredDate, boolean submittedForestCover) {
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", stockingStandardUnitId).addValue("id", openingId);
    List<String> su = jdbc.queryForList(SU_FOR_MESSAGE, p, String.class);
    String standardsUnitId = su.isEmpty() ? null : su.get(0);
    Long fc = jdbc.queryForObject(FOREST_COVER_COUNT, p, Long.class);
    boolean forestCover = fc != null && fc > 0;
    LocalDateTime declared = declaredDate == null ? null : declaredDate.atStartOfDay();
    List<DeclareEdit> out = new ArrayList<>();
    if ("FG".equals(type)) {
      List<Timestamp> due = jdbc.queryForList(FG_DUE_EARLY, p, Timestamp.class);
      LocalDateTime dueEarly = due.isEmpty() || due.get(0) == null ? null : due.get(0).toLocalDateTime();
      if (declared != null && dueEarly != null && declared.isBefore(dueEarly)) {
        out.add(new DeclareEdit(DeclareEdit.Kind.FG_BEFORE_DUE, standardsUnitId, type, declared, dueEarly));
      }
    }
    if (("FG".equals(type) || "NR".equals(type)) && !submittedForestCover && !forestCover) {
      out.add(new DeclareEdit(DeclareEdit.Kind.NO_FOREST_COVER, standardsUnitId, type, declared, null));
    }
    return out;
  }

  // ── CHANGE_ITEM (declaration write) ─────────────────────────────────

  /**
   * What {@code RESULTS_325_MILESTONES.CHANGE_ITEM} writes.
   *
   * @param declaredDate              the new declared date, null to clear it ("undeclare without note")
   * @param declaredUserid            {@code P_DECLARED_USERID} (stored only with a date)
   * @param extentFeasibleDeclaredInd DEP, stored as given ('Y' / 'N'; the column is NOT NULL)
   * @param revisionCount             the milestone row's revision count as loaded
   * @param commentText               {@code P_COMMENT_TEXT}: a new milestone comment, or null
   */
  public record Declaration(
      long openingId,
      long stockingStandardUnitId,
      String type,
      LocalDate declaredDate,
      String declaredUserid,
      String extentFeasibleDeclaredInd,
      long revisionCount,
      String commentText) {}

  /**
   * {@code CHANGE_ITEM}: DECLARE_EDITS (any failure throws), the optimistic-locked STOCKING_MILESTONE update
   * (audited as the SM trigger), the optional comment, then {@code DECLARE_SU_FG} for FG.
   * A stale or missing row is
   * {@code results.web.usr.database.record.modified:RESULTS_325_MILESTONES,CHANGE_ITEM,STOCKING_MILESTONE}.
   */
  public void declare(Declaration d, UserContext user) {
    List<DeclareEdit> edits = declareEdits(d.openingId(), d.stockingStandardUnitId(), d.type(), d.declaredDate(),
        false);
    if (!edits.isEmpty()) {
      throw new BusinessRuleException(edits.stream().map(DeclareEdit::online).toList());
    }
    RuleViolation modified = RevisionCheck.modified(PKG_325, "CHANGE_ITEM", "STOCKING_MILESTONE");
    MapSqlParameterSource key = key(d.stockingStandardUnitId(), d.type());
    Map<String, Object> before = one(jdbc.queryForList(MILESTONE_FOR_UPDATE, key), modified);
    boolean hasDate = d.declaredDate() != null;
    MapSqlParameterSource p = key(d.stockingStandardUnitId(), d.type())
        .addValue("declared", hasDate ? java.sql.Date.valueOf(d.declaredDate()) : null, Types.DATE)
        .addValue("declaredUserid", hasDate ? d.declaredUserid() : null, Types.VARCHAR)
        .addValue("declareInd", hasDate ? "Y" : "N")
        .addValue("hasDate", hasDate ? "Y" : "N")
        .addValue("ext", d.extentFeasibleDeclaredInd(), Types.VARCHAR)
        .addValue("user", user.userId())
        .addValue("rc", d.revisionCount());
    RevisionCheck.requireOneRow(jdbc.update(DECLARE, p), modified);
    audit.record("STOCKING_MILESTONE", "U", before, oneOrNull(jdbc.queryForList(MILESTONE_ROW, key)));
    if (d.commentText() != null && !d.commentText().isEmpty()) {
      insertComment(d.stockingStandardUnitId(), d.type(), d.commentText(), user);
    }
    if ("FG".equals(d.type())) {
      declareSuFg(d.openingId(), null, user);
    }
  }

  // ── DECLARE_SU_FG ───────────────────────────────────────────────────

  /**
   * {@code DECLARE_SU_FG}: recalculates the current land status (its error is discarded, as legacy), then moves
   * an APP opening whose FG milestones are all declared (or that has none) to FG. The opening update is audited
   * under the current event (the OPENING trigger) and does not bump the revision count (register R6, Keep: the
   * caller touches the opening).
   *
   * @param openingStatusCode the status, or null to read it ({@code RESULTS_GET_OPEN_STATUS})
   * @return true when the opening was moved to FG
   */
  public boolean declareSuFg(long openingId, String openingStatusCode, UserContext user) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId).addValue("user", user.userId());
    String status = openingStatusCode != null ? openingStatusCode : status(id);
    landStatus.updateCurrentLandStatus(openingId);
    Long undeclared = jdbc.queryForObject(FG_UNDECLARED_COUNT, id, Long.class);
    if ((undeclared == null || undeclared == 0) && "APP".equals(status)) {
      Map<String, Object> before = oneOrNull(jdbc.queryForList(OPENING_FOR_UPDATE, id));
      jdbc.update(OPENING_TO_FG, id);
      audit.record("OPENING", "U", before, oneOrNull(jdbc.queryForList(OPENING_ROW, id)));
      return true;
    }
    return false;
  }

  // ── UNDECLARE ───────────────────────────────────────────────────────

  /**
   * {@code UNDECLARE}, in legacy order:
   * <ol>
   *   <li>preserve the audit state; the daily MIL event "Milestone was modified." (status read from OPENING);</li>
   *   <li>the SU's {@code standards_unit_id} and the milestone row (missing: record.modified, legacy
   *       NO_DATA_FOUND);</li>
   *   <li>a forced MIL event "Milestone was undeclared.  SU:x  SSID:y  SMTC:t note";</li>
   *   <li>the comment "UNDECLARE: note" ({@link #insertComment});</li>
   *   <li>declared date / user cleared, declare_ind 'N', submitted date kept, revision-checked (R7: stale
   *       throws {@code record.modified:RESULTS_MILESTONES,UNDECLARE,STOCKING_MILESTONE});</li>
   *   <li>the forced event deleted when the SM update audited nothing; the audit state recovered;</li>
   *   <li>an FG opening with an undeclared FG milestone goes back to APP (revision + 1), audited under the
   *       recovered event.</li>
   * </ol>
   *
   * @param openingRevisionCount the opening revision the caller loaded, checked on the FG to APP update
   *                             (R7-style; legacy had no check); null for no check
   * @return true when the opening went back to APP
   */
  public boolean undeclare(long openingId, long stockingStandardUnitId, String type, String note,
      long revisionCount, Long openingRevisionCount, UserContext user) {
    RuleViolation modified = RevisionCheck.modified(PKG, "UNDECLARE", "STOCKING_MILESTONE");
    AuditContext saved = audit.preserve();
    audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", "Milestone was modified.", user.userId()));
    MapSqlParameterSource key = key(stockingStandardUnitId, type);
    List<String> su = jdbc.queryForList(STANDARDS_UNIT_ID, key, String.class);
    if (su.isEmpty()) throw new BusinessRuleException(modified);
    one(jdbc.queryForList(MILESTONE_ROW, key), modified);
    String description = "Milestone was undeclared." + "  SU:" + nz(su.get(0)) + "  SSID:" + stockingStandardUnitId
        + "  SMTC:" + nz(type) + " " + nz(note);
    AuditContext forced = audit.startEvent(
        AuditEventRequest.forOpening(openingId, "MIL", description, user.userId()).forced());
    insertComment(stockingStandardUnitId, type, "UNDECLARE: " + nz(note), user);
    Map<String, Object> before = one(jdbc.queryForList(MILESTONE_FOR_UPDATE, key), modified);
    RevisionCheck.requireOneRow(jdbc.update(UNDECLARE, key(stockingStandardUnitId, type)
        .addValue("user", user.userId()).addValue("rc", revisionCount)), modified);
    audit.record("STOCKING_MILESTONE", "U", before, oneOrNull(jdbc.queryForList(MILESTONE_ROW, key)));
    audit.deleteEmptyEvent(forced.eventId());
    audit.recover(saved);

    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId).addValue("user", user.userId());
    Long undeclared = jdbc.queryForObject(FG_UNDECLARED_COUNT, id, Long.class);
    String status = status(id);
    if ("FG".equals(status) && undeclared != null && undeclared != 0) {
      Map<String, Object> before2 = oneOrNull(jdbc.queryForList(OPENING_FOR_UPDATE, id));
      String sql = OPENING_TO_APP;
      if (openingRevisionCount != null) {
        sql += " AND revision_count = :rc";
        id.addValue("rc", openingRevisionCount);
      }
      RevisionCheck.requireOneRow(jdbc.update(sql, id), RevisionCheck.modified(PKG, "UNDECLARE", "OPENING"));
      audit.record("OPENING", "U", before2, oneOrNull(jdbc.queryForList(OPENING_ROW, id)));
      return true;
    }
    return false;
  }

  // ── INSERT_COMMENT ──────────────────────────────────────────────────

  /**
   * {@code INSERT_COMMENT}: a SILVICULTURE_COMMENT (source SU, type MILSTONE, comment_date SYSDATE, revision 1)
   * and its STOCKING_MILESTONE_CMT_LINK row. No audit (neither table has a trigger).
   *
   * @return the new {@code silviculture_comment_id}
   */
  public long insertComment(long stockingStandardUnitId, String type, String text, UserContext user) {
    long id = comments.nextCommentId();
    comments.insertComment(id, CommentOwner.SU, CommentOwner.MILESTONE_TYPE, text, user);
    comments.insertLink(milestoneOwner(stockingStandardUnitId, type), CommentOwner.MILESTONE_TYPE, id);
    return id;
  }

  /** The comment owner of a milestone (link table STOCKING_MILESTONE_CMT_LINK). */
  public static CommentOwner milestoneOwner(long stockingStandardUnitId, String type) {
    return new CommentOwner(CommentOwner.SU, null, stockingStandardUnitId, null, type, null);
  }

  // ── helpers ─────────────────────────────────────────────────────────

  private String status(MapSqlParameterSource id) {
    List<String> s = jdbc.queryForList(OPENING_STATUS, id, String.class);
    return s.isEmpty() ? null : s.get(0);
  }

  private static MapSqlParameterSource key(long ssu, String type) {
    return new MapSqlParameterSource("ssu", ssu).addValue("type", type);
  }

  private static Map<String, Object> one(List<Map<String, Object>> rows, RuleViolation missing) {
    if (rows.isEmpty()) throw new BusinessRuleException(missing);
    return rows.get(0);
  }

  private static Map<String, Object> oneOrNull(List<Map<String, Object>> rows) {
    return rows.isEmpty() ? null : rows.get(0);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
