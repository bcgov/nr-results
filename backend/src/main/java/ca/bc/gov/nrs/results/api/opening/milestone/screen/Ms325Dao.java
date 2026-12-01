package ca.bc.gov.nrs.results.api.opening.milestone.screen;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads of {@code RESULTS_325_MILESTONES.GET} (nr-mof-db {@code PACKAGE_BODIES/V9.00819__RESULTS_325_MILESTONES.sql}
 * lines 13-78) and the milestone comments legacy loaded with them ({@code Results325MilestonesCompositeBean.loadComments}
 * through RESULTS_131 / RESULTS_132 GET). SQL unverified against Oracle.
 */
@Repository
public class Ms325Dao {

  /** {@code P_COMPLIANCE_DATE_IND}: the opening category's compliance date rule (outer join, NULL when none). */
  public static final String COMPLIANCE_RULE =
      "SELECT rocmx.results_cmplnce_date_rule_id FROM the.opening o, the.results_open_ctgry_mlstne_xrf rocmx"
          + " WHERE o.opening_id = :id AND o.open_category_code = rocmx.open_category_code(+)";

  /** {@code RESULTS_FOREST_COVER_EXIST_IND(opening, 'N')}. */
  public static final String FOREST_COVER_COUNT = "SELECT COUNT(1) FROM the.forest_cover WHERE opening_id = :id";

  /**
   * The GET cursor. Legacy grouped the outer join with STOCKING_MILESTONE_CMT_LINK to get {@code comment_ind};
   * an EXISTS gives the same rows.
   */
  public static final String ROWS =
      "SELECT CASE WHEN EXISTS (SELECT 1 FROM the.stocking_milestone_cmt_link smcl"
          + " WHERE smcl.stocking_standard_unit_id = sm.stocking_standard_unit_id"
          + " AND smcl.silv_milestone_type_code = sm.silv_milestone_type_code) THEN 'Yes' ELSE 'No' END comment_ind,"
          + " ssu.stocking_standard_unit_id, ssu.standards_unit_id, ssu.net_area,"
          + " sm.early_offset_years, sm.late_offset_years,"
          + " TO_CHAR(sm.due_early_date, 'YYYY-MM') due_early_date, TO_CHAR(sm.due_late_date, 'YYYY-MM') due_late_date,"
          + " sm.silv_milestone_type_code silv_milestone_type, smtc.description silv_milestone,"
          + " TO_CHAR(sm.declared_date, 'YYYY-MM-DD') declared_date,"
          + " TO_CHAR(sm.declaration_submitted_date, 'YYYY-MM-DD') submission_date,"
          + " sm.declared_userid, sm.revision_count, sm.extent_feasible_declared_ind"
          + " FROM the.stocking_standard_unit ssu, the.stocking_milestone sm, the.silv_milestone_type_code smtc"
          + " WHERE ssu.opening_id = :id"
          + " AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id(+)"
          + " AND sm.silv_milestone_type_code = smtc.silv_milestone_type_code(+)"
          + " ORDER BY ssu.standards_unit_id,"
          + " DECODE(sm.silv_milestone_type_code, 'PH', 1, 'RG', 2, 'FG', 3, 'NR', 4)";

  /** The opening's milestone comments, in the RESULTS131 list order (date, then id). */
  public static final String COMMENTS =
      "SELECT smcl.stocking_standard_unit_id, smcl.silv_milestone_type_code, sc.silviculture_comment_id,"
          + " TO_CHAR(sc.comment_date, 'YYYY-MM-DD') comment_date, sc.comment_text, sc.update_userid,"
          + " sc.revision_count"
          + " FROM the.stocking_standard_unit ssu, the.stocking_milestone_cmt_link smcl, the.silviculture_comment sc"
          + " WHERE ssu.opening_id = :id AND smcl.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
          + " AND sc.silviculture_comment_id = smcl.silviculture_comment_id"
          + " AND sc.silv_comment_type_code = 'MILSTONE' AND sc.silv_comment_source_code = 'SU'"
          + " ORDER BY sc.comment_date, sc.silviculture_comment_id";

  /** One milestone of the opening, for the write checks (declared user and date, DEP). */
  public static final String MILESTONE =
      "SELECT sm.declared_userid, TO_CHAR(sm.declared_date, 'YYYY-MM-DD') declared_date,"
          + " sm.extent_feasible_declared_ind"
          + " FROM the.stocking_milestone sm, the.stocking_standard_unit ssu"
          + " WHERE ssu.opening_id = :id AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id"
          + " AND sm.stocking_standard_unit_id = :ssu AND sm.silv_milestone_type_code = :type";

  private final NamedParameterJdbcTemplate jdbc;

  public Ms325Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The first compliance rule (legacy SELECT INTO: TOO_MANY_ROWS for a category with two rules), "" for none. */
  public String complianceRule(long openingId) {
    List<String> r = jdbc.queryForList(COMPLIANCE_RULE, id(openingId), String.class);
    return r.isEmpty() || r.get(0) == null ? "" : r.get(0);
  }

  /** 'Y' when the opening has forest cover, else 'N'. */
  public String forestCoverExistInd(long openingId) {
    Long n = jdbc.queryForObject(FOREST_COVER_COUNT, id(openingId), Long.class);
    return n != null && n > 0 ? "Y" : "N";
  }

  /** The grid rows, upper-case column names. */
  public List<Map<String, Object>> rows(long openingId) {
    return jdbc.queryForList(ROWS, id(openingId));
  }

  /** Every milestone comment of the opening, upper-case column names. */
  public List<Map<String, Object>> comments(long openingId) {
    return jdbc.queryForList(COMMENTS, id(openingId));
  }

  /** The milestone if it belongs to the opening, else empty. */
  public List<Map<String, Object>> milestone(long openingId, long stockingStandardUnitId, String type) {
    return jdbc.queryForList(MILESTONE, id(openingId).addValue("ssu", stockingStandardUnitId).addValue("type", type));
  }

  private static MapSqlParameterSource id(long openingId) {
    return new MapSqlParameterSource("id", openingId);
  }
}
