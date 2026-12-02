package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The part of {@code RESULTS_SILVICULTURE_PROJECT} (nr-mof-db {@code PACKAGE_BODIES/V9.00878__...sql}) that
 * {@code RESULTS_ATU} and its callers use: the project business key ({@code get_key(project_id)} 1768-1790,
 * {@code get_project_id} 458-487), its status ({@code init} + {@code get_project_status_code}), the next project
 * unit ({@code get_next_project_unit_id} 1667-1690), and the derived status update
 * ({@code update_derived_project_status} 1502-1525 with {@code get_project_status} 1472-1495 and
 * {@code setup_audit} 1795-1810).
 */
@Component
public class AtuProjects {

  static final String KEY = "SELECT p.silviculture_project_id FROM the.silviculture_project p, the.org_unit o"
      + " WHERE p.silv_base_code = :base AND p.fiscal_year = :year AND o.org_unit_code = :org"
      + " AND o.org_unit_no = p.org_unit_no AND p.project_sequence = :seq";
  static final String STATUS =
      "SELECT silv_project_status_code FROM the.silviculture_project WHERE silviculture_project_id = :id";
  static final String PROJECT_ID = "SELECT p.silv_base_code, p.fiscal_year, o.org_unit_code, p.project_sequence"
      + " FROM the.silviculture_project p, the.org_unit o"
      + " WHERE p.silviculture_project_id = :id AND o.org_unit_no = p.org_unit_no";
  static final String NEXT_UNIT = "SELECT NVL(MAX(project_unit_id), 0) + 1 FROM the.activity_treatment_unit"
      + " WHERE silviculture_project_id = :id";
  static final String DERIVED_STATUS = "SELECT CASE"
      + " WHEN sp.silv_project_status_code = 'CAN' THEN sp.silv_project_status_code"
      + " WHEN COUNT(1) = COUNT(atu.atu_completion_date) THEN 'COM'"
      + " WHEN COUNT(atu.atu_completion_date) > 0 THEN 'ACT'"
      + " WHEN COUNT(1) > 0 THEN 'PLN'"
      + " ELSE NULL END project_status"
      + " FROM the.activity_treatment_unit atu, the.silviculture_project sp"
      + " WHERE sp.silviculture_project_id = :id"
      + " AND sp.silviculture_project_id = atu.silviculture_project_id(+)"
      + " GROUP BY sp.silv_project_status_code";
  static final String ROW = "SELECT * FROM the.silviculture_project WHERE silviculture_project_id = :id";
  // No revision check; the row count went to the project package's own error, never read (not propagated).
  static final String UPDATE_STATUS = "UPDATE the.silviculture_project SET silv_project_status_code = :status,"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE silviculture_project_id = :id";

  /** {@code setup_audit}'s event description. */
  public static final String AUDIT_DESCRIPTION = "Project details modified";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public AtuProjects(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /**
   * {@code get_key(p_project_id)}: base = SUBSTR(1,2), fiscal year = TO_NUMBER(SUBSTR(3,4)), org unit code =
   * SUBSTR(7,3), sequence = SUBSTR(10); the first matching project. Any exception (a non-numeric year) gives
   * NULL, as does a NULL / empty key.
   */
  public Long keyOf(String projectId) {
    if (projectId == null || projectId.isEmpty()) return null;
    BigDecimal year;
    try {
      String y = substr(projectId, 3, 4);
      year = y == null ? null : new BigDecimal(y.trim());
    } catch (NumberFormatException e) {
      return null;
    }
    String base = substr(projectId, 1, 2);
    String org = substr(projectId, 7, 3);
    String seq = substr(projectId, 10, Integer.MAX_VALUE);
    // A NULL part compares as unknown in Oracle: nothing matches.
    if (base == null || year == null || org == null || seq == null) return null;
    List<Long> v = jdbc.queryForList(KEY, new MapSqlParameterSource("base", base).addValue("year", year)
        .addValue("org", org).addValue("seq", seq), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code init(id)} + {@code get_project_status_code}: NULL for a NULL id or a missing project. */
  public String statusOf(Long silvicultureProjectId) {
    if (silvicultureProjectId == null) return null;
    List<String> v = jdbc.queryForList(STATUS, new MapSqlParameterSource("id", silvicultureProjectId), String.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code get_project_id(id)}: {@code base||fiscal_year||org_unit_code||sequence}, NULL if any part is NULL. */
  public String projectIdOf(Long silvicultureProjectId) {
    if (silvicultureProjectId == null) return null;
    List<Map<String, Object>> v =
        jdbc.queryForList(PROJECT_ID, new MapSqlParameterSource("id", silvicultureProjectId));
    if (v.isEmpty()) return null;
    Map<String, Object> r = v.get(0);
    Object base = r.get("SILV_BASE_CODE");
    Object year = r.get("FISCAL_YEAR");
    Object org = r.get("ORG_UNIT_CODE");
    Object seq = r.get("PROJECT_SEQUENCE");
    if (base == null || year == null || org == null || seq == null) return null;
    String y = year instanceof BigDecimal b ? b.toPlainString() : year.toString();
    return base + y + org + seq;
  }

  /** {@code get_next_project_unit_id(id)}: {@code NVL(MAX(project_unit_id),0)+1} over the project's ATUs. */
  long nextProjectUnitId(long silvicultureProjectId) {
    List<Long> v = jdbc.queryForList(NEXT_UNIT, new MapSqlParameterSource("id", silvicultureProjectId), Long.class);
    return v.isEmpty() || v.get(0) == null ? 1L : v.get(0);
  }

  /** {@code get_project_status}: CAN stays CAN; else COM / ACT / PLN / NULL from its ATUs' completion dates. */
  String derivedStatus(long silvicultureProjectId) {
    List<String> v =
        jdbc.queryForList(DERIVED_STATUS, new MapSqlParameterSource("id", silvicultureProjectId), String.class);
    // SELECT INTO without a handler: a missing project raised NO_DATA_FOUND (cannot happen: ATU_PROJ_FK).
    if (v.size() != 1) throw new IncorrectResultSizeDataAccessException(1, v.size());
    return v.get(0);
  }

  /**
   * {@code update_derived_project_status(id, user)}: when the derived status is not NULL, {@code setup_audit}
   * (a project 'UPD' "Project details modified" event, which <b>becomes the current audit event for the rest of
   * the transaction</b>, as legacy's RESULTS_GLOBALS did), then the status UPDATE (no revision check) and its
   * {@code RESULTS_SP_AR_IUD_TRG} details.
   */
  void updateDerivedProjectStatus(long silvicultureProjectId, UserContext user) {
    String status = derivedStatus(silvicultureProjectId);
    if (status == null) return;
    // setup_audit: reset_all; auditing 'N'; insert_audit_event(project, 'UPD', ...).
    audit.stop();
    audit.startEvent(AuditEventRequest.forProject(silvicultureProjectId, "UPD", AUDIT_DESCRIPTION, user.userId()));
    MapSqlParameterSource id = new MapSqlParameterSource("id", silvicultureProjectId);
    List<Map<String, Object>> before = jdbc.queryForList(ROW, id);
    jdbc.update(UPDATE_STATUS, new MapSqlParameterSource("status", status).addValue("user", user.userId())
        .addValue("id", silvicultureProjectId));
    List<Map<String, Object>> after = jdbc.queryForList(ROW, id);
    if (!before.isEmpty() && !after.isEmpty()) {
      audit.record("SILVICULTURE_PROJECT", "U", before.get(0), after.get(0));
    }
  }

  /** Oracle {@code SUBSTR(s, pos, len)} (1-based); an empty result is NULL. */
  static String substr(String s, int pos, int len) {
    if (s == null || pos > s.length()) return null;
    int end = (int) Math.min((long) pos - 1 + len, s.length());
    String r = s.substring(pos - 1, end);
    return r.isEmpty() ? null : r;
  }
}
