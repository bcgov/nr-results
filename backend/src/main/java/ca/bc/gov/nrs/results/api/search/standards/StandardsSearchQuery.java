package ca.bc.gov.nrs.results.api.search.standards;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * RESULTS_501_STDS_SRCH.GET (nr-mof-db PACKAGE_BODIES/V9.00830) as table SQL.
 * The statement is assembled clause by clause in the package's order, with
 * bind variables where the package concatenated literals.
 *
 * <p>Quirks kept on purpose:
 * <ul>
 *   <li>A Standards ID ignores every other criterion except FSP ID and Default Standards
 *       Indicator (package lines 50-63 run before the IF at line 112).</li>
 *   <li>The FSP join stays an outer join to <em>all</em> of the regime's FSPs, so an FSP ID
 *       search also returns the regime's rows for its other FSPs.</li>
 *   <li>Preferred and acceptable species share one {@code standards_regime_layer} alias, so
 *       both must be on the same layer.</li>
 *   <li>The BGC criteria filter the site-series rows before FIRST_VALUE, so the BGC column
 *       shows the first <em>matching</em> site series, not the regime's first.</li>
 *   <li>Name, objective, geographic and BGC criteria are {@code LIKE '%x%'}: case-sensitive, and a
 *       user-typed % or _ is a wildcard.</li>
 *   <li>A whitespace-only text criterion is applied (PL/SQL {@code IS NOT NULL} is true for it).</li>
 * </ul>
 *
 * <p>The package also selected RESULTS_GET_FSP_ID_LIST and
 * RESULTS_GET_FSP_WITH_AMD_LIST per row. Both depend only on the regime, so
 * they never changed which rows DISTINCT kept; {@link StandardsSearchService}
 * rebuilds them for the page's regimes (D2: no legacy PL/SQL).
 */
final class StandardsSearchQuery {

  private StandardsSearchQuery() {}

  /**
   * Criteria after forceFormats and client resolution. Text values are passed
   * as entered; null (or "") means the package's {@code IS NULL}.
   */
  record Criteria(
      Long orgUnitNo, String clientNumber, Long standardsRegimeId, String standardsRegimeName, Long fspId,
      String defaultInd, String standardsObjective, String geographicDescription, String statusCode,
      String preferredSpecies, String acceptableSpecies, String bgcZoneCode, String bgcSubzoneCode,
      String bgcVariant, String bgcPhase, String becSiteSeries, String becSiteType, String becSeral) {}

  record Query(String sql, MapSqlParameterSource params) {}

  static final String COLUMNS = "standards_regime_id, has_fsp, standards_regime_name, fsp_id, default_ind,"
      + " standards_objective, bgc, client_number, description, expiry_date";

  private static String firstValue(String col) {
    return "FIRST_VALUE(srss." + col + ") OVER (PARTITION BY srss.standards_regime_id"
        + " ORDER BY srss.standard_regime_site_series_id)";
  }

  /** The package's statement without its ORDER BY. */
  static Query build(Criteria c) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    String select = "SELECT DISTINCT sr.standards_regime_id"
        // results_get_fsp_id_list(...) IS NOT NULL, which is all the Details routing used
        + ", CASE WHEN EXISTS (SELECT 1 FROM the.fsp_standards_regime_xref x"
        + " WHERE x.standards_regime_id = sr.standards_regime_id) THEN 'Y' ELSE 'N' END has_fsp"
        + ", sr.standards_regime_name, fsrx.fsp_id, sr.mof_default_standard_ind default_ind, sr.standards_objective"
        + ", " + firstValue("bgc_zone_code") + "||' '||" + firstValue("bgc_subzone_code") + "||' '||"
        + firstValue("bgc_variant") + "||' '||" + firstValue("bgc_phase") + "||' '||"
        + firstValue("bec_site_series") + "||' '||" + firstValue("bec_site_type") + "||' '||"
        + firstValue("bec_seral") + " bgc"
        + ", src.client_number, srsc.description"
        + ", TO_CHAR(sr.expiry_date, 'YYYY-MM-DD') expiry_date";
    StringBuilder from = new StringBuilder(" FROM the.standards_regime sr, the.fsp_standards_regime_xref fsrx,"
        + " the.standards_regime_site_series srss, the.standards_regime_status_code srsc,"
        + " the.standards_regime_client src, the.standards_regime_org_unit srou");
    StringBuilder where = new StringBuilder(" WHERE sr.standards_regime_id = srss.standards_regime_id(+)"
        + " AND sr.standards_regime_status_code = srsc.standards_regime_status_code(+)"
        + " AND sr.standards_regime_id = srou.standards_regime_id(+)"
        + " AND sr.standards_regime_id = src.standards_regime_id(+)"
        + " AND sr.standards_regime_id = fsrx.standards_regime_id(+)");

    // Lines 50-57: the FSP filter, an inline view of the XREF rows for that FSP.
    if (c.fspId() != null) {
      from.append(", (SELECT tx.fsp_id, tx.standards_regime_id FROM the.fsp_standards_regime_xref tx"
          + " WHERE tx.fsp_id = :fspId) tmp");
      where.append(" AND sr.standards_regime_id = tmp.standards_regime_id");
      p.addValue("fspId", c.fspId());
    }
    // Lines 59-63.
    if (has(c.defaultInd())) {
      where.append(" AND sr.mof_default_standard_ind = :defaultInd");
      p.addValue("defaultInd", c.defaultInd());
    }

    if (c.standardsRegimeId() != null) {
      // "ignore other criteria"
      where.append(" AND sr.standards_regime_id = :regimeId");
      p.addValue("regimeId", c.standardsRegimeId());
    } else {
      if (c.orgUnitNo() != null) {
        where.append(" AND srou.org_unit_no = :orgUnitNo");
        p.addValue("orgUnitNo", c.orgUnitNo());
      }
      if (has(c.clientNumber())) {
        where.append(" AND src.client_number = :clientNumber");
        p.addValue("clientNumber", c.clientNumber());
      }
      like(where, p, "sr.standards_regime_name", "name", c.standardsRegimeName());
      like(where, p, "sr.standards_objective", "objective", c.standardsObjective());
      like(where, p, "sr.geographic_description", "geographic", c.geographicDescription());
      if (has(c.statusCode())) {
        where.append(" AND sr.standards_regime_status_code = :statusCode");
        p.addValue("statusCode", c.statusCode());
      }
      if (has(c.preferredSpecies()) || has(c.acceptableSpecies())) {
        from.append(", the.standards_regime_layer srl");
        if (has(c.preferredSpecies())) {
          from.append(", the.standards_regime_layer_species psrls");
          where.append(" AND srl.standards_regime_layer_id = psrls.standards_regime_layer_id"
              + " AND sr.standards_regime_id = srl.standards_regime_id"
              + " AND psrls.silv_tree_species_code = :preferred AND psrls.preferred_ind = 'Y'");
          p.addValue("preferred", c.preferredSpecies());
        }
        if (has(c.acceptableSpecies())) {
          from.append(", the.standards_regime_layer_species asrls");
          where.append(" AND srl.standards_regime_layer_id = asrls.standards_regime_layer_id"
              + " AND sr.standards_regime_id = srl.standards_regime_id"
              + " AND asrls.silv_tree_species_code = :acceptable AND asrls.preferred_ind = 'N'");
          p.addValue("acceptable", c.acceptableSpecies());
        }
      }
      like(where, p, "srss.bgc_zone_code", "bgcZone", c.bgcZoneCode());
      like(where, p, "srss.bgc_subzone_code", "bgcSubzone", c.bgcSubzoneCode());
      like(where, p, "srss.bgc_variant", "bgcVariant", c.bgcVariant());
      like(where, p, "srss.bgc_phase", "bgcPhase", c.bgcPhase());
      like(where, p, "srss.bec_site_series", "becSiteSeries", c.becSiteSeries());
      like(where, p, "srss.bec_site_type", "becSiteType", c.becSiteType());
      like(where, p, "srss.bec_seral", "becSeral", c.becSeral());
    }
    return new Query(select + from + where, p);
  }

  /** {@code col LIKE '%x%'}: the package doubled quotes; a bind needs no escaping. */
  private static void like(StringBuilder where, MapSqlParameterSource p, String col, String name, String value) {
    if (!has(value)) return;
    where.append(" AND ").append(col).append(" LIKE '%'||:").append(name).append("||'%'");
    p.addValue(name, value);
  }

  /** PL/SQL {@code IS NOT NULL}: Oracle stores '' as NULL; whitespace is a value. */
  static boolean has(String s) {
    return s != null && !s.isEmpty();
  }
}
