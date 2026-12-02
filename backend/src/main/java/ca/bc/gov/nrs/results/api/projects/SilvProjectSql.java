package ca.bc.gov.nrs.results.api.projects;

/**
 * SQL forms of the {@code RESULTS_SILVICULTURE_PROJECT} read functions the 520 / 521 / 525 queries call per row
 * (nr-mof-db {@code PACKAGE_BODIES/V9.00878__RESULTS_SILVICULTURE_PROJECT.sql}; docs/legacy/plsql-catalog.md
 * "Derived figures"). Each expression is correlated on the outer alias {@code p} (SILVICULTURE_PROJECT).
 * Unverified against Oracle (no database in this phase).
 */
final class SilvProjectSql {

  private SilvProjectSql() {}

  /** {@code build_project_id(p.silv_base_code, p.fiscal_year, o.org_unit_code, p.project_sequence)}. */
  static final String PROJECT_ID = "CASE WHEN p.silv_base_code IS NOT NULL AND p.fiscal_year IS NOT NULL"
      + " AND o.org_unit_code IS NOT NULL AND p.project_sequence IS NOT NULL"
      + " THEN p.silv_base_code || TO_CHAR(p.fiscal_year) || o.org_unit_code || p.project_sequence END";

  /**
   * {@code get_completion_date(p.id, p.silv_project_status_code)} (1083-1119): CAN is the latest completion date
   * truncated, or today when none is complete; otherwise the latest completion date only when every unit is
   * complete (NULL with no units: COUNT(1) = 0 = COUNT(date) and MAX is NULL).
   */
  static final String COMPLETION_DATE = "(SELECT CASE WHEN p.silv_project_status_code = 'CAN' THEN"
      + " CASE WHEN COUNT(u.atu_completion_date) > 0 THEN TRUNC(MAX(u.atu_completion_date)) ELSE TRUNC(SYSDATE) END"
      + " WHEN COUNT(1) = COUNT(u.atu_completion_date) THEN MAX(u.atu_completion_date) END"
      + " FROM the.activity_treatment_unit u WHERE u.silviculture_project_id = p.silviculture_project_id)";

  /**
   * {@code get_total_bid_price(p.id)} (1443-1469): per unit, trees x per-tree bid (planned planting stock) for a
   * TRE project's PL units, planned plots x unit bid for a PT project's SU units, else planned amount x unit bid;
   * {@code ROUND(NVL(SUM, 0), 2)}.
   */
  static final String TOTAL_BID_PRICE = "(SELECT ROUND(NVL(SUM(CASE"
      + " WHEN p.unit_bid_code = 'TRE' AND u.silv_base_code = 'PL' THEN (SELECT SUM(pr.number_planted"
      + " * pr.bid_price_per_tree) FROM the.planting_rslt pr"
      + " WHERE pr.activity_treatment_unit_id = u.activity_treatment_unit_id AND pr.results_ind = 'N')"
      + " WHEN p.unit_bid_code = 'PT' AND u.silv_base_code = 'SU' THEN u.survey_planned_num_plots * u.unit_bid_price"
      + " ELSE u.planned_treatment_amount * u.unit_bid_price END), 0), 2)"
      + " FROM the.activity_treatment_unit u WHERE u.silviculture_project_id = p.silviculture_project_id)";

  /**
   * The 520 / 521 row columns ({@code RESULTS_520_PROJECT_SEARCH.get} / {@code RESULTS_521_OPENING_PROJ_LIST}
   * {@code get_list}); needs {@code p} (project), {@code o} (its ORG_UNIT) and {@code a} (CLIENT_ACRONYM, outer).
   */
  static final String ROW_COLUMNS = "p.silviculture_project_id, " + PROJECT_ID + " AS project_id,"
      + " p.project_location, p.dist_admin_zone, TO_CHAR(p.start_date, 'YYYY-MM-DD') AS start_date,"
      + " TO_CHAR(" + COMPLETION_DATE + ", 'YYYY-MM-DD') AS completion_date,"
      + " p.silv_project_status_code AS project_status_code,"
      + " NVL(a.client_acronym, p.client_number) AS client_number, p.client_number AS client_number_raw,"
      + " " + TOTAL_BID_PRICE + " AS total_bid_price";
}
