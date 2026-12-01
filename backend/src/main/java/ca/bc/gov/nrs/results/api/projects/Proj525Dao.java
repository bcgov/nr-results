package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table SQL of RESULTS525 Maintain Project: {@code RESULTS_525_MAINTAIN_PROJECTS.get} cursors, the
 * {@code RESULTS_SILVICULTURE_PROJECT} entity writes and validation counts, and {@code RESULTS_105_ACTIVITY_SEARCH
 * .assign_activities} (nr-mof-db {@code PACKAGE_BODIES/V9.00837}, {@code V9.00878}, {@code V9.00784}). Unverified
 * against Oracle.
 */
@Repository
public class Proj525Dao {

  static final String TABLE = "the.silviculture_project";

  /** The project cursor of {@code get} (aggregates are added by {@link #figures}). */
  static final String PROJECT = "SELECT p.silviculture_project_id, " + SilvProjectSql.PROJECT_ID + " AS project_id,"
      + " p.silv_base_code, p.fiscal_year, p.org_unit_no, p.project_sequence, p.project_location,"
      + " p.silv_project_status_code, p.client_number, TO_CHAR(p.start_date, 'YYYY-MM-DD') AS start_date,"
      + " TO_CHAR(p.view_date, 'YYYY-MM-DD') AS view_date, p.coordinator_userid, p.overhead_cost,"
      + " p.crew_contract_hire_code, p.dist_admin_zone, p.unit_bid_code, o.org_unit_code,"
      + " (SELECT DECODE(COUNT(1), 0, 'N', 'Y') FROM the.silv_project_comment_link l"
      + " WHERE l.silviculture_project_id = p.silviculture_project_id) AS project_comments_ind,"
      + " " + SilvProjectSql.TOTAL_BID_PRICE + " AS total_bid_price,"
      + " TO_CHAR(" + SilvProjectSql.COMPLETION_DATE + ", 'YYYY-MM-DD') AS completion_date, p.revision_count"
      + " FROM the.silviculture_project p JOIN the.org_unit o ON o.org_unit_no = p.org_unit_no"
      + " WHERE p.silviculture_project_id = :id";

  /** The units cursor of {@code get}: the project's activities by project unit id. */
  static final String UNITS = "SELECT a.silviculture_project_id, a.project_unit_id,"
      + " CASE WHEN TRIM(op.mapsheet_grid) IS NULL AND TRIM(op.mapsheet_letter) IS NULL"
      + " AND TRIM(op.mapsheet_square) IS NULL AND TRIM(op.mapsheet_quad) IS NULL"
      + " AND TRIM(op.mapsheet_sub_quad) IS NULL AND TRIM(op.opening_number) IS NULL THEN NULL"
      + " ELSE UPPER(LPAD(TRIM(op.mapsheet_grid), 3) || TRIM(op.mapsheet_letter) || ' ' || TRIM(op.mapsheet_square)"
      + " || ' ' || NVL(TRIM(op.mapsheet_quad), '0') || '.' || NVL(TRIM(op.mapsheet_sub_quad), '0') || ' '"
      + " || LPAD(TRIM(op.opening_number), 4)) END AS opening_mapsheet,"
      + " a.activity_treatment_unit_id, a.opening_id, a.silv_base_code,"
      + " DECODE(a.results_ind, 'Y', a.silv_technique_code, a.plan_silv_technique_code) AS silv_technique_code,"
      + " DECODE(a.results_ind, 'Y', a.silv_method_code, a.plan_silv_method_code) AS silv_method_code,"
      + " op.dist_admin_zone,"
      + " DECODE(a.results_ind, 'Y', a.treatment_amount, a.planned_treatment_amount) AS treatment_amount,"
      + " TRIM(TO_CHAR(a.unit_bid_price, '9999990.00')) AS unit_bid_price,"
      + " TO_CHAR(a.atu_completion_date, 'YYYY-MM-DD') AS completion_date, a.actual_treatment_cost,"
      + " a.revision_count AS atu_revision_count"
      + " FROM the.activity_treatment_unit a JOIN the.opening op ON op.opening_id = a.opening_id"
      + " WHERE a.silviculture_project_id = :id ORDER BY a.project_unit_id";

  private final NamedParameterJdbcTemplate jdbc;

  public Proj525Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static MapSqlParameterSource id(long id) {
    return new MapSqlParameterSource("id", id);
  }

  // ── reads ─────────────────────────────────────────────────────────────

  /** The project cursor row (upper-case keys), or null. */
  public Map<String, Object> project(long id) {
    List<Map<String, Object>> r = jdbc.queryForList(PROJECT, id(id));
    return r.isEmpty() ? null : r.get(0);
  }

  /** The units cursor. */
  public List<Map<String, Object>> units(long id) {
    return jdbc.queryForList(UNITS, id(id));
  }

  /**
   * {@code get_key(base, fiscal_year, org_unit_code, sequence)} (org code overload): the first matching project,
   * exact-case on every piece. Null when none (or the year is not a number).
   */
  public Long keyOf(SilvProjectKey k) {
    BigDecimal year;
    try {
      year = new BigDecimal(k.fiscalYear().trim());
    } catch (NumberFormatException e) {
      return null;
    }
    List<Long> v = jdbc.queryForList("SELECT p.silviculture_project_id FROM the.silviculture_project p,"
            + " the.org_unit o WHERE p.silv_base_code = :base AND p.fiscal_year = :year AND o.org_unit_code = :org"
            + " AND o.org_unit_no = p.org_unit_no AND p.project_sequence = :seq",
        new MapSqlParameterSource("base", k.silvBaseCode()).addValue("year", year)
            .addValue("org", k.orgUnitCode()).addValue("seq", k.projectSequence()), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** The full SILVICULTURE_PROJECT row (upper-case columns) for audit and rules, or null. */
  public Map<String, Object> row(long id) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM the.silviculture_project"
        + " WHERE silviculture_project_id = :id", id(id));
    return r.isEmpty() ? null : r.get(0);
  }

  /** The same row FOR UPDATE (before image of a change / delete). */
  public Map<String, Object> lockRow(long id) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM the.silviculture_project"
        + " WHERE silviculture_project_id = :id FOR UPDATE", id(id));
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * {@code c_activity}: {@code COUNT(1)} and {@code COUNT(atu_completion_date)} of the project's activities (a
   * NULL id counts nothing, as {@code = NULL} matched nothing).
   */
  public SilvProjectRules.ActivityCounts activityCounts(Long id) {
    if (id == null) return new SilvProjectRules.ActivityCounts(0, 0);
    Map<String, Object> r = jdbc.queryForMap("SELECT COUNT(1) AS count_all, COUNT(atu_completion_date)"
        + " AS count_completed FROM the.activity_treatment_unit WHERE silviculture_project_id = :id", id(id));
    return new SilvProjectRules.ActivityCounts(((Number) r.get("COUNT_ALL")).longValue(),
        ((Number) r.get("COUNT_COMPLETED")).longValue());
  }

  /** {@code validate_dup_project}: the first project with the business key (fiscal year as given), or null. */
  public Long duplicate(String base, BigDecimal fiscalYear, Long orgUnitNo, String sequence) {
    if (base == null || fiscalYear == null || orgUnitNo == null || sequence == null) return null;
    List<Long> v = jdbc.queryForList("SELECT silviculture_project_id FROM the.silviculture_project"
            + " WHERE silv_base_code = :base AND fiscal_year = :fy AND org_unit_no = :org AND project_sequence = :seq",
        new MapSqlParameterSource("base", base).addValue("fy", fiscalYear).addValue("org", orgUnitNo)
            .addValue("seq", sequence), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code validate_admin_zone}: the (org unit, zone) pair exists in SILV_ADMIN_ZONE. */
  public boolean adminZoneOfOrg(long orgUnitNo, String zone) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.silv_admin_zone WHERE org_unit_no = :org"
        + " AND dist_admin_zone = :zone", new MapSqlParameterSource("org", orgUnitNo).addValue("zone", zone),
        Integer.class);
    return n != null && n > 0;
  }

  /** {@code validate_start_date}: activities completed before the start date. */
  public long completedBefore(Long id, java.time.LocalDate startDate) {
    if (id == null || startDate == null) return 0;
    Long n = jdbc.queryForObject("SELECT COUNT(1) FROM the.activity_treatment_unit WHERE silviculture_project_id"
        + " = :id AND atu_completion_date < :start", id(id).addValue("start", startDate), Long.class);
    return n == null ? 0 : n;
  }

  /** The derived figures' aggregates (one query per legacy function group). */
  public SilvProjectFigures.Aggregates figures(long id, String unitBidCode) {
    MapSqlParameterSource p = id(id);
    Map<String, Object> u = jdbc.queryForMap("SELECT SUM(actual_treatment_cost) AS actual_cost,"
        + " SUM(planned_treatment_cost) AS planned_cost, COUNT(atu_completion_date) AS completed,"
        + " ROUND(SUM(CASE WHEN results_ind = 'Y' AND silv_activity_measurement_code = 'HA'"
        + " THEN treatment_amount END), 1) AS completed_area,"
        + " ROUND(SUM(CASE WHEN results_ind = 'N' AND silv_activity_measurement_code = 'HA'"
        + " THEN planned_treatment_amount END), 1) AS remaining_area,"
        + " SUM(CASE WHEN results_ind = 'Y' AND silv_base_code = 'SU' THEN survey_actual_num_plots END)"
        + " AS completed_plots,"
        + " SUM(CASE WHEN results_ind = 'N' AND silv_base_code = 'SU' THEN survey_planned_num_plots END)"
        + " AS remaining_plots"
        + " FROM the.activity_treatment_unit WHERE silviculture_project_id = :id", p);
    Map<String, Object> t = jdbc.queryForMap("SELECT"
        + " SUM(CASE WHEN atu.results_ind = 'Y' AND pr.results_ind = 'Y' THEN pr.number_planted END)"
        + " AS completed_trees,"
        + " SUM(CASE WHEN pr.results_ind = 'N' THEN pr.number_planted END) AS planned_trees,"
        + " SUM(CASE WHEN pr.results_ind = 'Y' THEN pr.number_planted END) AS actual_trees"
        + " FROM the.activity_treatment_unit atu, the.planting_rslt pr WHERE atu.silviculture_project_id = :id"
        + " AND pr.activity_treatment_unit_id = atu.activity_treatment_unit_id AND atu.silv_base_code = 'PL'", p);
    Map<String, Object> bid;
    BigDecimal costSum;
    BigDecimal amountSum;
    BigDecimal costBidSum;
    if ("TRE".equals(unitBidCode)) {
      bid = jdbc.queryForMap("SELECT AVG(pr.bid_price_per_tree) AS avg_price, SUM(a.unit_bid_price) AS bid_sum"
          + " FROM the.planting_rslt pr, the.activity_treatment_unit a WHERE a.silviculture_project_id = :id"
          + " AND pr.activity_treatment_unit_id = a.activity_treatment_unit_id AND pr.results_ind = 'N'"
          + " AND pr.bid_price_per_tree > 0", p);
      costSum = dec(jdbc.queryForMap("SELECT SUM(a.planned_treatment_cost) AS cost_sum"
          + " FROM the.activity_treatment_unit a WHERE a.silviculture_project_id = :id AND EXISTS (SELECT 1"
          + " FROM the.planting_rslt r WHERE r.activity_treatment_unit_id = a.activity_treatment_unit_id)", p)
          .get("COST_SUM"));
      Map<String, Object> trees = jdbc.queryForMap("SELECT SUM(pr.number_planted) AS amount_sum,"
          + " SUM(a.unit_bid_price) AS bid_sum FROM the.planting_rslt pr, the.activity_treatment_unit a"
          + " WHERE a.silviculture_project_id = :id AND pr.activity_treatment_unit_id = a.activity_treatment_unit_id"
          + " AND a.silv_base_code = 'PL' AND pr.results_ind = 'N' AND pr.number_planted > 0", p);
      amountSum = dec(trees.get("AMOUNT_SUM"));
      costBidSum = dec(trees.get("BID_SUM"));
    } else {
      bid = jdbc.queryForMap("SELECT AVG(a.unit_bid_price) AS avg_price, SUM(a.unit_bid_price) AS bid_sum"
          + " FROM the.activity_treatment_unit a WHERE a.silviculture_project_id = :id AND a.unit_bid_price > 0", p);
      boolean plots = "PT".equals(unitBidCode);
      String where = plots
          ? " AND a.silv_base_code = 'SU' AND a.survey_planned_num_plots > 0"
          : " AND a.silv_activity_measurement_code = :code AND a.planned_treatment_amount > 0";
      String amount = plots ? "a.survey_planned_num_plots" : "a.planned_treatment_amount";
      Map<String, Object> c = jdbc.queryForMap("SELECT SUM(a.planned_treatment_cost) AS cost_sum, SUM(" + amount
          + ") AS amount_sum, SUM(a.unit_bid_price) AS bid_sum FROM the.activity_treatment_unit a"
          + " WHERE a.silviculture_project_id = :id" + where, id(id).addValue("code", unitBidCode));
      costSum = dec(c.get("COST_SUM"));
      amountSum = dec(c.get("AMOUNT_SUM"));
      costBidSum = dec(c.get("BID_SUM"));
    }
    return new SilvProjectFigures.Aggregates(dec(u.get("ACTUAL_COST")), dec(u.get("PLANNED_COST")),
        ((Number) u.get("COMPLETED")).longValue(), dec(u.get("COMPLETED_AREA")), dec(u.get("REMAINING_AREA")),
        dec(u.get("COMPLETED_PLOTS")), dec(u.get("REMAINING_PLOTS")), dec(t.get("COMPLETED_TREES")),
        dec(t.get("PLANNED_TREES")), dec(t.get("ACTUAL_TREES")), dec(bid.get("AVG_PRICE")), dec(bid.get("BID_SUM")),
        costSum, amountSum, costBidSum);
  }

  static BigDecimal dec(Object o) {
    if (o == null) return null;
    if (o instanceof BigDecimal b) return b;
    return new BigDecimal(o.toString());
  }

  // ── writes ────────────────────────────────────────────────────────────

  /** {@code proj_seq.NEXTVAL}. */
  public long nextId() {
    Long v = jdbc.queryForObject("SELECT the.proj_seq.NEXTVAL FROM dual", new MapSqlParameterSource(), Long.class);
    if (v == null) throw new IllegalStateException("proj_seq returned no value");
    return v;
  }

  /** {@code add}'s INSERT of every column (entry = update user, one SYSDATE, revision 1). */
  public void insert(long id, SilvProjectRules.Values v, UserContext user) {
    jdbc.update("INSERT INTO the.silviculture_project (silviculture_project_id, silv_base_code, fiscal_year,"
            + " org_unit_no, project_sequence, project_location, silv_project_status_code, client_number, start_date,"
            + " view_date, coordinator_userid, overhead_cost, crew_contract_hire_code, dist_admin_zone, unit_bid_code, "
            + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :base, :fy, :org, :seq, :loc, :status, :client, :start,"
            + " :view, :coord, :overhead, :crew, :zone, :ubc, " + AuditColumns.INSERT_VALUES + ")",
        values(AuditColumns.forInsert(user).addValue("id", id), v));
  }

  static MapSqlParameterSource values(MapSqlParameterSource p, SilvProjectRules.Values v) {
    return p.addValue("base", v.silvBaseCode()).addValue("fy", v.fiscalYear()).addValue("org", v.orgUnitNo())
        .addValue("seq", v.projectSequence()).addValue("loc", v.projectLocation())
        .addValue("status", v.projectStatusCode()).addValue("client", v.clientNumber())
        .addValue("start", v.startDate()).addValue("view", v.viewDate()).addValue("coord", v.coordinatorUserid())
        .addValue("overhead", v.overheadCost()).addValue("crew", v.crewContractHireCode())
        .addValue("zone", v.distAdminZone()).addValue("ubc", v.unitBidCode());
  }

  /** {@code remove_all(p_silviculture_project_id)}: the comment links, then (finding none left) the comments. */
  public void removeComments(long id) {
    jdbc.update("DELETE FROM the.silv_project_comment_link WHERE silviculture_project_id = :id", id(id));
    // Legacy order kept (register R47): the links are already gone, so this deletes nothing.
    jdbc.update("DELETE FROM the.silviculture_comment WHERE silviculture_comment_id IN (SELECT"
        + " silviculture_comment_id FROM the.silv_project_comment_link WHERE silviculture_project_id = :id)", id(id));
  }

  /**
   * {@code assign_activities} step 1: every listed activity joins the project, numbered {@code ROWNUM} above the
   * project's highest unit (read once, statement-level consistency), no ATU revision check, no audit.
   */
  public int assignActivities(long projectId, List<Long> atuIds, UserContext user) {
    return jdbc.update("UPDATE the.activity_treatment_unit SET silviculture_project_id = :proj,"
        + " project_unit_id = ROWNUM + (SELECT NVL(MAX(project_unit_id), 0) FROM the.activity_treatment_unit"
        + " WHERE silviculture_project_id = :proj), update_userid = :user, update_timestamp = SYSDATE,"
        + " revision_count = revision_count + 1 WHERE activity_treatment_unit_id IN (:ids)",
        new MapSqlParameterSource("proj", projectId).addValue("user", user.userId()).addValue("ids", atuIds));
  }
}
