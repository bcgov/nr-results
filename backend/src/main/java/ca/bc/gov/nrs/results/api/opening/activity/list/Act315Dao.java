package ca.bc.gov.nrs.results.api.opening.activity.list;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The read SQL of {@code RESULTS_315_ACTIVITIES.get} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00810__RESULTS_315_ACTIVITIES.sql} 9-104). No order here: legacy ordered by a constant,
 * {@link Act315Sort} orders the rows.
 */
@Component
public class Act315Dao {

  /** Body 32-46: an SXTRIAL comment linked to the opening. */
  static final String TRIAL_COMMENT = "SELECT COUNT(*) FROM dual WHERE EXISTS (SELECT 1"
      + " FROM the.opening_comment_link ocl, the.silviculture_comment sc"
      + " WHERE ocl.opening_id = :id AND ocl.silviculture_comment_id = sc.silviculture_comment_id"
      + " AND sc.silv_comment_type_code = 'SXTRIAL')";

  /** Body 22-28 (cursor c_disturb): both columns are MAX(atu_start_date) (legacy bug kept). */
  static final String MAX_DISTURBANCE = "SELECT TO_CHAR(MAX(atu_start_date), 'YYYY-MM-DD') max_start,"
      + " TO_CHAR(MAX(atu_start_date), 'YYYY-MM-DD') max_end"
      + " FROM the.activity_treatment_unit WHERE opening_id = :id AND silv_base_code = 'DN'";

  /**
   * Body 62-97: the cursor. {@code RESULTS_GET_COMMENT(atu, NULL)} is the correlated EXISTS (same tables as
   * {@code AtuDao.COUNT_COMMENTS}); {@code build_project_id} is composed in Java from the project columns.
   */
  static final String ROWS = "SELECT atu.results_ind, atu.activity_treatment_unit_id, atu.silv_base_code,"
      + " CASE WHEN atu.silv_base_code = 'DN' THEN atu.disturbance_code"
      + "      WHEN atu.silv_base_code <> 'DN' THEN DECODE(atu.results_ind, 'Y', atu.silv_technique_code,"
      + " atu.plan_silv_technique_code) END silv_technique_code,"
      + " CASE WHEN atu.silv_base_code = 'DN' THEN atu.silv_system_code"
      + "      WHEN atu.silv_base_code <> 'DN' THEN DECODE(atu.results_ind, 'Y', atu.silv_method_code,"
      + " atu.plan_silv_method_code) END silv_method_code,"
      + " DECODE(atu.results_ind, 'Y', atu.silv_objective_code_1 || '  ' || atu.silv_objective_code_2 || '  '"
      + " || atu.silv_objective_code_3, atu.plan_silv_objective_code_1 || '  ' || atu.plan_silv_objective_code_2"
      + " || '  ' || atu.plan_silv_objective_code_3) silv_objective,"
      + " TO_CHAR(atu.atu_start_date, 'YYYY-MM-DD') atu_start_date,"
      + " DECODE(atu.results_ind, 'Y', TO_CHAR(atu.atu_completion_date, 'YYYY-MM-DD'),"
      + " TO_CHAR(atu.planned_date, 'YYYY-MM-DD')) completion_date,"
      + " TO_CHAR(atu.planned_date, 'YYYY-MM-DD') planned_date,"
      + " DECODE(atu.results_ind, 'Y', atu.treatment_amount, atu.planned_treatment_amount) treatment_amount,"
      + " DECODE(atu.results_ind, 'Y', atu.silv_fund_srce_code, atu.plan_silv_fund_srce_code) silv_fund_srce_code,"
      + " p.silv_base_code project_base, p.fiscal_year project_year, o.org_unit_code project_org,"
      + " p.project_sequence project_seq,"
      + " CASE WHEN EXISTS (SELECT 1 FROM the.activity_tu_comment_link atcl, the.silviculture_comment sc"
      + "   WHERE atcl.activity_treatment_unit_id = atu.activity_treatment_unit_id"
      + "   AND atcl.silviculture_comment_id = sc.silviculture_comment_id) THEN 'Y' ELSE 'N' END cmt,"
      // Map: legacy showed the rendered-image flag; maps are now drawn live from the geometry (Q12).
      + " CASE WHEN EXISTS (SELECT 1 FROM the.activity_treatment_geometry atg"
      + "   WHERE atg.activity_treatment_unit_id = atu.activity_treatment_unit_id) THEN 'Y' ELSE 'N' END map,"
      + " atu.revision_count"
      + " FROM the.activity_treatment_unit atu, the.silviculture_project p,"
      + " the.org_unit o"
      + " WHERE atu.opening_id = :id"
      + " AND p.silviculture_project_id(+) = atu.silviculture_project_id"
      + " AND o.org_unit_no(+) = p.org_unit_no";

  private final NamedParameterJdbcTemplate jdbc;

  public Act315Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** {@code p_trial_comment}: 'Yes' / 'No'. */
  public String trialComment(long openingId) {
    List<Long> v = jdbc.queryForList(TRIAL_COMMENT, id(openingId), Long.class);
    return !v.isEmpty() && v.get(0) != null && v.get(0) > 0 ? "Yes" : "No";
  }

  /** {@code p_max_disturbance_start_date, p_max_disturbance_end_date}. */
  public String[] maxDisturbanceDates(long openingId) {
    List<String[]> v = jdbc.query(MAX_DISTURBANCE, id(openingId),
        (rs, i) -> new String[] {nvl(rs.getString(1)), nvl(rs.getString(2))});
    return v.isEmpty() ? new String[] {"", ""} : v.get(0);
  }

  /** The cursor rows, unordered. */
  public List<Act315Row> rows(long openingId) {
    return jdbc.query(ROWS, id(openingId), Act315Dao::row);
  }

  static Act315Row row(ResultSet rs, int i) throws SQLException {
    return new Act315Row(
        nvl(rs.getString("results_ind")),
        rs.getLong("activity_treatment_unit_id"),
        nvl(rs.getString("silv_base_code")),
        nvl(rs.getString("silv_technique_code")),
        nvl(rs.getString("silv_method_code")),
        objective(rs.getString("silv_objective")),
        nvl(rs.getString("atu_start_date")),
        nvl(rs.getString("completion_date")),
        nvl(rs.getString("planned_date")),
        number(rs.getBigDecimal("treatment_amount")),
        nvl(rs.getString("silv_fund_srce_code")),
        projectId(rs.getString("project_base"), rs.getBigDecimal("project_year"), rs.getString("project_org"),
            rs.getString("project_seq")),
        nvl(rs.getString("cmt")),
        nvl(rs.getString("map")),
        rs.getLong("revision_count"));
  }

  /**
   * {@code obj1||'  '||obj2||'  '||obj3}: Oracle concatenation of NULLs gives the separators only, so a row without
   * objectives shows four spaces (rendered blank). Kept as legacy built it.
   */
  static String objective(String v) {
    return v == null ? "" : v;
  }

  /**
   * {@code RESULTS_SILVICULTURE_PROJECT.build_project_id(base, fiscal_year, org_unit_code, sequence)}
   * (V9.00878 430-457): the concatenation, or NULL when any part is NULL.
   */
  static String projectId(String base, BigDecimal year, String org, String seq) {
    if (base == null || year == null || org == null || seq == null) return "";
    return base + year.toPlainString() + org + seq;
  }

  /** The NUMBER as the legacy JDBC adaptor showed it ({@code getString}): no trailing zeros. */
  static String number(BigDecimal v) {
    if (v == null) return "";
    BigDecimal s = v.stripTrailingZeros();
    return (s.scale() < 0 ? s.setScale(0) : s).toPlainString();
  }

  private static String nvl(String s) {
    return s == null ? "" : s;
  }

  private static MapSqlParameterSource id(long id) {
    return new MapSqlParameterSource("id", id);
  }
}
