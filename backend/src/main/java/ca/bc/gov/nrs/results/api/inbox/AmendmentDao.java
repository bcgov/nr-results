package ca.bc.gov.nrs.results.api.inbox;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The OPENING / OPENING_AMENDMENT_HISTORY statements of {@code RESULTS_201_INBOX_SRCH} CHANGE and
 * APPROVE_AMENDMENT (nr-mof-db {@code PACKAGE_BODIES/V9.00793__RESULTS_201_INBOX_SRCH.sql:2120-2312}).
 * OPENING_AMENDMENT_HISTORY has no audit trigger. SQL unverified against Oracle.
 */
@Repository
public class AmendmentDao {

  /** {@code RESULTS_GET_AMENDMENT_NUMBER}: MAX amendment number while the opening is AMD or SUB, else NULL. */
  static final String CURRENT_AMENDMENT = "SELECT MAX(h.opening_amendment_number)"
      + " FROM the.opening_amendment_history h, the.opening o WHERE o.opening_id = :id"
      + " AND o.opening_status_code IN ('AMD', 'SUB') AND o.opening_id = h.opening_id";

  static final String SUBMISSION = "SELECT submitted_by_userid, TO_CHAR(submitted_date,'YYYY-MM-DD') submitted"
      + " FROM the.opening_amendment_history WHERE opening_id = :id AND opening_amendment_number = :amd";

  static final String ADMIN_DISTRICT = "SELECT admin_district_no FROM the.opening WHERE opening_id = :id";

  /** approve_amendment step 9 (no revision check). */
  static final String OAH_APPROVE = "UPDATE the.opening_amendment_history SET app_ent_by_userid = :user,"
      + " approve_date = SYSDATE, update_userid = :user, update_timestamp = SYSDATE,"
      + " revision_count = revision_count + 1 WHERE opening_id = :id AND opening_amendment_number = :amd";

  /** approve_amendment step 10: no revision check (p_revision_count ignored). */
  static final String OPENING_APPROVE_AMENDMENT = "UPDATE the.opening SET opening_status_code = 'APP',"
      + " revision_count = revision_count + 1, update_userid = :user, update_timestamp = SYSDATE"
      + " WHERE opening_id = :id";

  /** CHANGE 'DFT': approve a draft opening, with the revision check. */
  static final String OPENING_ACCEPT_DRAFT = "UPDATE the.opening SET opening_status_code = 'APP',"
      + " approve_date = SYSDATE, app_ent_by_userid = :user, revision_count = revision_count + 1,"
      + " update_userid = :user, update_timestamp = SYSDATE WHERE opening_id = :id AND revision_count = :rc";

  /** CHANGE 'SUB' + REJECT step 3 (no revision check). */
  static final String OAH_TOUCH = "UPDATE the.opening_amendment_history SET update_userid = :user,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :id AND opening_amendment_number = :amd";

  /** CHANGE 'SUB' + REJECT step 4. */
  static final String OPENING_REJECT = "UPDATE the.opening SET opening_status_code = 'AMD',"
      + " revision_count = revision_count + 1, update_userid = :user, update_timestamp = SYSDATE"
      + " WHERE opening_id = :id AND revision_count = :rc";

  /** approve_amendment's c_date_rule_id (first row). */
  static final String DATE_RULE = "SELECT rocmx.results_cmplnce_date_rule_id FROM the.opening o,"
      + " the.results_open_ctgry_mlstne_xrf rocmx WHERE o.opening_id = :id"
      + " AND o.open_category_code = rocmx.open_category_code";

  static final String SSU_IDS = "SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
      + " WHERE opening_id = :id";

  /** MAINLINE's {@code p_audit_event_id := MAX(results_audit_event_id)} for the opening. */
  static final String LAST_EVENT = "SELECT MAX(results_audit_event_id) FROM the.results_audit_event"
      + " WHERE opening_id = :id";

  private final NamedParameterJdbcTemplate jdbc;

  public AmendmentDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Integer currentAmendmentNumber(long openingId) {
    return jdbc.queryForObject(CURRENT_AMENDMENT, id(openingId), Integer.class);
  }

  /** The submitter and submit date (YYYY-MM-DD) of the amendment, as the inbox row carried them. */
  public String[] submission(long openingId, Integer amendmentNumber) {
    List<Map<String, Object>> r = jdbc.queryForList(SUBMISSION, id(openingId).addValue("amd", amendmentNumber));
    if (r.isEmpty()) return new String[] {"", ""};
    return new String[] {nz(r.get(0).get("SUBMITTED_BY_USERID")), nz(r.get(0).get("SUBMITTED"))};
  }

  public Long adminDistrict(long openingId) {
    List<Long> v = jdbc.queryForList(ADMIN_DISTRICT, id(openingId), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  public int approveAmendmentHistory(long openingId, Integer amd, String userId) {
    return jdbc.update(OAH_APPROVE, id(openingId).addValue("amd", amd).addValue("user", userId));
  }

  public int approveAmendedOpening(long openingId, String userId) {
    return jdbc.update(OPENING_APPROVE_AMENDMENT, id(openingId).addValue("user", userId));
  }

  public int acceptDraft(long openingId, long revisionCount, String userId) {
    return jdbc.update(OPENING_ACCEPT_DRAFT, id(openingId).addValue("rc", revisionCount).addValue("user", userId));
  }

  public int touchAmendmentHistory(long openingId, Integer amd, String userId) {
    return jdbc.update(OAH_TOUCH, id(openingId).addValue("amd", amd).addValue("user", userId));
  }

  public int rejectOpening(long openingId, long revisionCount, String userId) {
    return jdbc.update(OPENING_REJECT, id(openingId).addValue("rc", revisionCount).addValue("user", userId));
  }

  public boolean hasComplianceDateRule(long openingId) {
    List<Object> v = jdbc.queryForList(DATE_RULE, id(openingId), Object.class);
    return !v.isEmpty() && v.get(0) != null;
  }

  public List<Long> standardsUnitIds(long openingId) {
    return jdbc.queryForList(SSU_IDS, id(openingId), Long.class);
  }

  public Long lastAuditEventId(long openingId) {
    return jdbc.queryForObject(LAST_EVENT, id(openingId), Long.class);
  }

  private static MapSqlParameterSource id(long openingId) {
    return new MapSqlParameterSource("id", openingId);
  }

  private static String nz(Object o) {
    return o == null ? "" : o.toString();
  }
}
