package ca.bc.gov.nrs.results.api.projects;

import java.math.BigDecimal;
import java.util.Locale;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * {@code RESULTS_520_PROJECT_SEARCH.get} (nr-mof-db {@code PACKAGE_BODIES/V9.00835}; docs/legacy/plsql-catalog.md
 * "RESULTS_520_PROJECT_SEARCH"), built with bind variables instead of legacy's concatenated literals.
 *
 * <ul>
 *   <li>Each project-id piece that is not empty filters its column (base and org code upper-cased by the caller and
 *       again in SQL, sequence upper-cased in SQL, fiscal year as a number).</li>
 *   <li>With all four pieces every other criterion is ignored.</li>
 *   <li>Otherwise each other criterion applies when {@code TRIM(x) IS NOT NULL}.</li>
 *   <li>Order: base, fiscal year, org unit code, sequence. No row limit and no data security (every user sees every
 *       project).</li>
 * </ul>
 */
final class Proj520Query {

  record Query(String sql, MapSqlParameterSource params) {}

  static final String FROM = " FROM the.silviculture_project p JOIN the.org_unit o ON o.org_unit_no = p.org_unit_no"
      + " LEFT JOIN the.client_acronym a ON a.client_number = p.client_number WHERE 1 = 1";

  static final String ORDER = " ORDER BY p.silv_base_code, p.fiscal_year, o.org_unit_code, p.project_sequence";

  private Proj520Query() {}

  /** {@code r} has been validated and its client resolved. */
  static Query build(Proj520Request r) {
    SilvProjectKey k = SilvProjectKey.parse(r.searchProjectId());
    StringBuilder sql = new StringBuilder("SELECT ").append(SilvProjectSql.ROW_COLUMNS).append(FROM);
    MapSqlParameterSource p = new MapSqlParameterSource();
    if (!k.silvBaseCode().isEmpty()) {
      sql.append(" AND p.silv_base_code = UPPER(:base)");
      p.addValue("base", k.silvBaseCode().toUpperCase(Locale.ROOT));
    }
    if (!k.fiscalYear().isEmpty()) {
      sql.append(" AND p.fiscal_year = :fy");
      p.addValue("fy", new BigDecimal(k.fiscalYear().trim()));
    }
    if (!k.orgUnitCode().isEmpty()) {
      sql.append(" AND o.org_unit_code = UPPER(:orgCode)");
      p.addValue("orgCode", k.orgUnitCode().toUpperCase(Locale.ROOT));
    }
    if (!k.projectSequence().isEmpty()) {
      sql.append(" AND p.project_sequence = UPPER(:seq)");
      p.addValue("seq", k.projectSequence());
    }
    if (!k.complete()) other(r, sql, p);
    sql.append(ORDER);
    return new Query(sql.toString(), p);
  }

  private static void other(Proj520Request r, StringBuilder sql, MapSqlParameterSource p) {
    if (has(r.orgUnitNo())) {
      sql.append(" AND p.org_unit_no = :orgUnitNo");
      p.addValue("orgUnitNo", new BigDecimal(r.orgUnitNo().trim()));
    }
    if (has(r.clientNumber())) {
      sql.append(" AND p.client_number = :client");
      p.addValue("client", r.clientNumber().trim());
    }
    if (has(r.dateFrom()) || has(r.dateTo())) {
      String column = switch (r.dateSearchType()) {
        case "START" -> "p.start_date";
        case "COMPLETE" -> SilvProjectSql.COMPLETION_DATE;
        case "UPDATE" -> "p.update_timestamp";
        // RAISE_APPLICATION_ERROR(-20001, ...): a system error in legacy.
        default -> throw new IllegalArgumentException("p_date_search_type contains an invalid setting");
      };
      sql.append(" AND ").append(column)
          .append(" BETWEEN TO_DATE(NVL(:dateFrom, '0001-01-01') || ' 00:00:00', 'YYYY-MM-DD HH24:MI:SS')")
          .append(" AND TO_DATE(NVL(:dateTo, '9999-12-31') || ' 23:59:59', 'YYYY-MM-DD HH24:MI:SS')");
      p.addValue("dateFrom", has(r.dateFrom()) ? r.dateFrom().trim() : null, java.sql.Types.VARCHAR);
      p.addValue("dateTo", has(r.dateTo()) ? r.dateTo().trim() : null, java.sql.Types.VARCHAR);
    }
    if (has(r.projectStatusCode())) {
      sql.append(" AND p.silv_project_status_code = :status");
      p.addValue("status", r.projectStatusCode());
    }
    if (has(r.projectTypeCode())) {
      sql.append(" AND p.silv_base_code = :type");
      p.addValue("type", r.projectTypeCode());
    }
    if (has(r.adminZone())) {
      sql.append(" AND p.dist_admin_zone = :zone");
      p.addValue("zone", r.adminZone());
    }
    if (has(r.totalBidPriceFrom()) || has(r.totalBidPriceTo())) {
      sql.append(" AND ").append(SilvProjectSql.TOTAL_BID_PRICE)
          .append(" BETWEEN NVL(:bidFrom, 0) AND NVL(:bidTo, 999999999999999)");
      p.addValue("bidFrom", has(r.totalBidPriceFrom()) ? new BigDecimal(r.totalBidPriceFrom().trim()) : null,
          java.sql.Types.NUMERIC);
      p.addValue("bidTo", has(r.totalBidPriceTo()) ? new BigDecimal(r.totalBidPriceTo().trim()) : null,
          java.sql.Types.NUMERIC);
    }
  }

  /** {@code TRIM(x) IS NOT NULL}. */
  static boolean has(String s) {
    return s != null && !s.trim().isEmpty();
  }
}
