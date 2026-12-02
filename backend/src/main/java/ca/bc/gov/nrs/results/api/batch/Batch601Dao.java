package ca.bc.gov.nrs.results.api.batch;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.EmptySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The {@code RESULTS_601_BATCH_SCRIPT} cursors as direct SQL (no PL/SQL). Spec: docs/legacy/plsql-catalog.md
 * "RESULTS_601_BATCH_SCRIPT" (nr-results {@code database/ddl/pkg/RESULTS_601_BATCH_SCRIPT.pks}, identical to
 * nr-mof-db V8.00980 / V9.00843), docs/legacy/business-rules-java.md "B2". <b>Unverified against Oracle.</b>
 *
 * <p>Ported rules:
 * <ul>
 *   <li>The {@code IS_*_OVERDUE} helpers become inline predicates with the intended whole-day arithmetic
 *   {@code TRUNC(SYSDATE) - TRUNC(submitted_date)} (legacy {@code CONVERT_TO_DATE(date, 'MM-DD-YYYY')} passed a
 *   format as the error indicator and depended on the session NLS_DATE_FORMAT; docs/batch.md "Legacy defects"):
 *   amalgamations, amendments and standards proposals {@code > 60}, relief applications {@code >= 60}.</li>
 *   <li>{@code GET_CLIENT_NAME(opening)}: the prime licence's client number by the R, then O cut block client,
 *   then A forest file client tier, named with {@link ClientDao#clientName} ({@code SIL_GET_CLIENT_NAME}).
 *   Legacy fetched the first row of a tier; here the lowest client number of the tier.</li>
 *   <li>The district address comes from the inner join to {@code RESULTS_DISTRICT_PROFILE} (a district
 *   without a profile row gets no row at all), as legacy.</li>
 *   <li>Legacy had no ORDER BY; rows are ordered by org unit and id (positional ORDER BY, valid with DISTINCT) so the e-mails are deterministic.</li>
 * </ul>
 */
@Repository
public class Batch601Dao {

  /** {@code GET_CLIENT_NAME(p_opening_id)}'s client number, for the opening alias {@code o}. */
  static final String PRIME_CLIENT_NUMBER = "COALESCE("
      + "(SELECT MIN(cbc.client_number) FROM the.cut_block_client cbc, the.cut_block_open_admin cboa"
      + " WHERE cbc.cb_skey = cboa.cb_skey AND cboa.opening_id = o.opening_id"
      + " AND cbc.cut_block_client_type_code = 'R' AND cboa.opening_prime_licence_ind = 'Y'),"
      + " (SELECT MIN(cbc.client_number) FROM the.cut_block_client cbc, the.cut_block_open_admin cboa"
      + " WHERE cbc.cb_skey = cboa.cb_skey AND cboa.opening_id = o.opening_id"
      + " AND cbc.cut_block_client_type_code = 'O' AND cboa.opening_prime_licence_ind = 'Y'),"
      + " (SELECT MIN(ffc.client_number) FROM the.forest_file_client ffc, the.cut_block_open_admin cboa"
      + " WHERE ffc.forest_file_id = cboa.forest_file_id AND cboa.opening_id = o.opening_id"
      + " AND ffc.forest_file_client_type_code = 'A' AND cboa.opening_prime_licence_ind = 'Y'))";

  /**
   * {@code GET_OVERDUE_AMALG_OPENINGS} with {@code IS_OPENING_AMALG_OVERDUE}. Legacy had no status test (every
   * amalgamation older than 60 days, approved ones included, forever); here only the pending request, whose new
   * opening is still {@code AMG} (approval sets it APP, rejection deletes it). Register: docs/batch.md.
   */
  static final String OVERDUE_AMALGAMATIONS = "SELECT DISTINCT oa.opening_id AS item_id,"
      + " TO_CHAR(oa.submitted_date, 'YYYY-MM-DD') AS submitted_date,"
      + " " + PRIME_CLIENT_NUMBER + " AS client_number,"
      + " TRUNC(SYSDATE - oa.submitted_date) AS days_overdue,"
      + " ou.org_unit_no, ou.org_unit_name AS district_name,"
      + " rdp.inbox_notifier_email_address AS district_email_address"
      + " FROM the.opening o, the.opening_amalgamation oa, the.org_unit ou, the.results_district_profile rdp"
      + " WHERE o.opening_id = oa.opening_id"
      + " AND o.opening_status_code = 'AMG'"
      + " AND TRUNC(SYSDATE) - TRUNC(oa.submitted_date) > 60"
      + " AND o.org_unit_no = ou.org_unit_no"
      + " AND o.org_unit_no = rdp.org_unit_no"
      + " ORDER BY 5, 1";

  /**
   * {@code GET_OVERDUE_AMENDMENTS} with {@code IS_AMENDMENT_OVERDUE}: one row per {@code STOCKING_STANDARD_UNIT_AMD}
   * row (no DISTINCT), the latest unapproved amendment of a {@code SUB} opening. As legacy, the district is
   * {@code ADMIN_DISTRICT_NO} but the address is the profile of {@code ORG_UNIT_NO} (kept).
   */
  static final String OVERDUE_AMENDMENTS = "SELECT ssua.stocking_standard_unit_id AS item_id,"
      + " TO_CHAR(oah.submitted_date, 'YYYY-MM-DD') AS submitted_date,"
      + " " + PRIME_CLIENT_NUMBER + " AS client_number,"
      + " TRUNC(SYSDATE - oah.submitted_date) AS days_overdue,"
      + " ou.org_unit_no, ou.org_unit_name AS district_name,"
      + " rdp.inbox_notifier_email_address AS district_email_address"
      + " FROM the.stocking_standard_unit_amd ssua, the.opening o, the.opening_amendment_history oah,"
      + " the.org_unit ou, the.results_district_profile rdp"
      + " WHERE o.opening_id = ssua.opening_id"
      + " AND oah.opening_id = ssua.opening_id"
      + " AND oah.opening_amendment_number = (SELECT MAX(h.opening_amendment_number)"
      + " FROM the.opening_amendment_history h WHERE h.opening_id = ssua.opening_id AND h.approve_date IS NULL)"
      + " AND o.opening_status_code = 'SUB'"
      + " AND TRUNC(SYSDATE) - TRUNC(oah.submitted_date) > 60"
      + " AND o.admin_district_no = ou.org_unit_no"
      + " AND o.org_unit_no = rdp.org_unit_no"
      + " ORDER BY 5, 1";

  /** {@code GET_OVERDUE_FRPA_APPS} with {@code IS_FRPA_APP_OVERDUE} ({@code >= 60}, status {@code SUB}). */
  static final String OVERDUE_RELIEF_APPLICATIONS = "SELECT sra.silv_relief_application_id AS item_id,"
      + " TO_CHAR(sra.submitted_date, 'YYYY-MM-DD') AS submitted_date,"
      + " " + PRIME_CLIENT_NUMBER + " AS client_number,"
      + " TRUNC(SYSDATE - sra.submitted_date) AS days_overdue,"
      + " ou.org_unit_no, ou.org_unit_name AS district_name,"
      + " rdp.inbox_notifier_email_address AS district_email_address"
      + " FROM the.silv_relief_application sra, the.opening o, the.org_unit ou,"
      + " the.results_district_profile rdp, the.activity_treatment_unit tu"
      + " WHERE sra.silv_relief_appl_status_code = 'SUB'"
      + " AND TRUNC(SYSDATE) - TRUNC(sra.submitted_date) >= 60"
      + " AND tu.activity_treatment_unit_id = sra.activity_treatment_unit_id"
      + " AND o.opening_id = tu.opening_id"
      + " AND o.org_unit_no = ou.org_unit_no"
      + " AND o.org_unit_no = rdp.org_unit_no"
      + " ORDER BY 5, 1";

  /**
   * {@code GET_OVERDUE_STANDARD_PROPOSALS} with {@code IS_STANDARD_PROPOSAL_OVERDUE} ({@code > 60}, status
   * {@code SUB}), one row per regime org unit. The submitter is {@code SIL_GET_CLIENT_NAME(SUBMITTED_BY_USERID)}:
   * a user id looked up as a client number (kept; usually "Information is Not Available").
   */
  static final String OVERDUE_STANDARDS_PROPOSALS = "SELECT sreg.standards_regime_id AS item_id,"
      + " TO_CHAR(sreg.submitted_date, 'YYYY-MM-DD') AS submitted_date,"
      + " sreg.submitted_by_userid AS client_number,"
      + " TRUNC(SYSDATE - sreg.submitted_date) AS days_overdue,"
      + " ou.org_unit_no, ou.org_unit_name AS district_name,"
      + " rdp.inbox_notifier_email_address AS district_email_address"
      + " FROM the.standards_regime sreg, the.standards_regime_org_unit sou, the.org_unit ou,"
      + " the.results_district_profile rdp"
      + " WHERE sreg.standards_regime_status_code = 'SUB'"
      + " AND TRUNC(SYSDATE) - TRUNC(sreg.submitted_date) > 60"
      + " AND sreg.standards_regime_id = sou.standards_regime_id"
      + " AND sou.org_unit_no = ou.org_unit_no"
      + " AND sou.org_unit_no = rdp.org_unit_no"
      + " ORDER BY 5, 1";

  /**
   * {@code GET_SUBMITTED_AMENDMENTS}: openings with a {@code SUB} audit event of the last 24 hours whose
   * {@code EMAIL_SENT_IND} is not 'Y' ({@code NOT rae.email_sent_ind = 'Y'}, so NULL is excluded too), with an
   * SSU_AMD row and an {@code AMD} audit event, and a district profile for {@code ORG_UNIT_NO}. The legacy inner
   * joins to SSU_AMD and the AMD event only filtered (DISTINCT), so they are EXISTS here; the event id is added
   * so the batch can mark exactly the notified events; {@link #submittedAmendments} folds the rows back to the
   * legacy DISTINCT columns.
   */
  static final String SUBMITTED_AMENDMENTS = "SELECT DISTINCT o.opening_id AS item_id,"
      + " TO_CHAR(rae.action_date, 'YYYY-MM-DD') AS submitted_date,"
      + " " + PRIME_CLIENT_NUMBER + " AS client_number,"
      + " 1 AS days_overdue,"
      + " ou.org_unit_no, ou.org_unit_name AS district_name,"
      + " rdp.inbox_notifier_email_address AS district_email_address,"
      + " rae.results_audit_event_id AS audit_event_id"
      + " FROM the.opening o"
      + " INNER JOIN the.results_audit_event rae ON o.opening_id = rae.opening_id"
      + " AND rae.results_audit_action_code = 'SUB'"
      + " AND NOT rae.email_sent_ind = 'Y'"
      + " AND rae.action_date IS NOT NULL"
      + " AND (SYSDATE - rae.action_date) < 1"
      + " INNER JOIN the.org_unit ou ON ou.org_unit_no = o.org_unit_no"
      + " INNER JOIN the.results_district_profile rdp ON rdp.org_unit_no = o.org_unit_no"
      + " WHERE EXISTS (SELECT 1 FROM the.stocking_standard_unit_amd ssua WHERE ssua.opening_id = o.opening_id)"
      + " AND EXISTS (SELECT 1 FROM the.results_audit_event rae2 WHERE rae2.opening_id = o.opening_id"
      + " AND rae2.results_audit_action_code = 'AMD')"
      + " ORDER BY 5, 1, 2, 8";

  /**
   * Legacy {@code set_email_sent_ind} set every {@code SUB} event of the last 24 hours to 'Y' before any
   * e-mail went out; here only the events a sent district e-mail covered (USER_ID untouched, as legacy).
   */
  static final String MARK_EMAIL_SENT = "UPDATE the.results_audit_event SET email_sent_ind = 'Y'"
      + " WHERE results_audit_event_id IN (:ids) AND results_audit_action_code = 'SUB'";

  private final NamedParameterJdbcTemplate jdbc;
  private final ClientDao clients;

  public Batch601Dao(NamedParameterJdbcTemplate jdbc, ClientDao clients) {
    this.jdbc = jdbc;
    this.clients = clients;
  }

  /** Cursor rows before the submitter is named. */
  record RawRow(String id, String submittedDate, String clientNumber, String daysOverdue, String orgUnitNo,
      String districtName, String districtEmail, Long auditEventId) {}

  public List<Batch601Item> overdueAmalgamations(ClientNames names) {
    return items(Batch601ItemType.OPENING, OVERDUE_AMALGAMATIONS, names);
  }

  public List<Batch601Item> overdueAmendments(ClientNames names) {
    return items(Batch601ItemType.AMENDMENT, OVERDUE_AMENDMENTS, names);
  }

  public List<Batch601Item> overdueReliefApplications(ClientNames names) {
    return items(Batch601ItemType.FRPA, OVERDUE_RELIEF_APPLICATIONS, names);
  }

  public List<Batch601Item> overdueStandardsProposals(ClientNames names) {
    return items(Batch601ItemType.REGIME, OVERDUE_STANDARDS_PROPOSALS, names);
  }

  /** Cursor 5, folded to the legacy DISTINCT rows (first-seen order), each with its SUB audit event ids. */
  public List<Batch601Item> submittedAmendments(ClientNames names) {
    List<RawRow> raw = jdbc.query(SUBMITTED_AMENDMENTS, EmptySqlParameterSource.INSTANCE, Batch601Dao::raw);
    Map<List<String>, List<Long>> folded = new LinkedHashMap<>();
    Map<List<String>, RawRow> first = new HashMap<>();
    for (RawRow r : raw) {
      List<String> key = java.util.Arrays.asList(r.id(), r.submittedDate(), r.clientNumber(), r.orgUnitNo(),
          r.districtName(), r.districtEmail());
      first.putIfAbsent(key, r);
      List<Long> ids = folded.computeIfAbsent(key, k -> new ArrayList<>());
      if (r.auditEventId() != null && !ids.contains(r.auditEventId())) ids.add(r.auditEventId());
    }
    List<Batch601Item> out = new ArrayList<>();
    folded.forEach((key, ids) -> out.add(item(Batch601ItemType.SUBMITTED_AMENDMENTS, first.get(key), names, ids)));
    return out;
  }

  /** Marks the notified SUB events {@code EMAIL_SENT_IND = 'Y'}; returns the rows updated. */
  public int markEmailSent(Collection<Long> auditEventIds) {
    if (auditEventIds == null || auditEventIds.isEmpty()) return 0;
    return jdbc.update(MARK_EMAIL_SENT, new MapSqlParameterSource("ids", List.copyOf(auditEventIds)));
  }

  /** A per-run cache of {@code SIL_GET_CLIENT_NAME} lookups. */
  public ClientNames clientNames() {
    return new ClientNames(clients);
  }

  /** {@code SIL_GET_CLIENT_NAME} with a cache, for one batch run. */
  public static final class ClientNames {
    private final ClientDao clients;
    private final Map<String, Optional<String>> cache = new HashMap<>();

    ClientNames(ClientDao clients) {
      this.clients = clients;
    }

    /** The client's display name, or null (NULL client number or not found). */
    public String name(String clientNumber) {
      if (clientNumber == null || clientNumber.isBlank()) return null;
      return cache.computeIfAbsent(clientNumber, n -> Optional.ofNullable(clients.clientName(n))).orElse(null);
    }
  }

  private List<Batch601Item> items(Batch601ItemType type, String sql, ClientNames names) {
    List<RawRow> raw = jdbc.query(sql, EmptySqlParameterSource.INSTANCE, Batch601Dao::raw);
    List<Batch601Item> out = new ArrayList<>(raw.size());
    for (RawRow r : raw) out.add(item(type, r, names, List.of()));
    return out;
  }

  private static Batch601Item item(Batch601ItemType type, RawRow r, ClientNames names, List<Long> eventIds) {
    return new Batch601Item(type, r.id(), r.submittedDate(), names.name(r.clientNumber()), r.daysOverdue(),
        r.orgUnitNo(), r.districtName(), r.districtEmail(), eventIds);
  }

  static RawRow raw(ResultSet rs, int rowNum) throws SQLException {
    Long eventId = null;
    if (hasColumn(rs, "AUDIT_EVENT_ID")) {
      BigDecimal e = rs.getBigDecimal("AUDIT_EVENT_ID");
      eventId = e == null ? null : e.longValue();
    }
    return new RawRow(text(rs, "ITEM_ID"), rs.getString("SUBMITTED_DATE"), text(rs, "CLIENT_NUMBER"),
        text(rs, "DAYS_OVERDUE"), text(rs, "ORG_UNIT_NO"), rs.getString("DISTRICT_NAME"),
        rs.getString("DISTRICT_EMAIL_ADDRESS"), eventId);
  }

  /** Legacy {@code rs.getString} of a NUMBER: the plain decimal text. */
  private static String text(ResultSet rs, String column) throws SQLException {
    Object v = rs.getObject(column);
    if (v == null) return null;
    if (v instanceof BigDecimal d) return d.stripTrailingZeros().toPlainString();
    if (v instanceof Number n) return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
    return Objects.toString(v);
  }

  private static boolean hasColumn(ResultSet rs, String column) throws SQLException {
    var md = rs.getMetaData();
    for (int i = 1; i <= md.getColumnCount(); i++) {
      if (column.equalsIgnoreCase(md.getColumnLabel(i))) return true;
    }
    return false;
  }
}
