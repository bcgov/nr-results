package ca.bc.gov.nrs.results.api.opening.stocking.common;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_VALIDATE_BGC} (nr-mof-db {@code FUNCTIONS/V10.01510__RESULTS_VALIDATE_BGC.sql}; docs/legacy/
 * business-rules-java.md B4), shared by RESULTS311 (live SU) and RESULTS312 (amendment), with bind variables
 * instead of the legacy literal SQL. Each value is trimmed, stripped of {@code '} and {@code %}, and upper-cased;
 * BEC_CODE_TABLE is outer-joined to BEC_SITE_SERIES on zone, subzone, phase and variant. From the most specific
 * level up, an entered value must match (case-insensitive) and a level left blank under an entered more specific
 * one must be blank (seral has no blank rule); the zone is always compared, and a blank zone never matches. On a
 * match only the entered values are replaced by the stored ones (trimmed), the zone always, as the IN OUT
 * parameters were.
 */
@Component
public class ValidateBgc {

  private final NamedParameterJdbcTemplate jdbc;

  public ValidateBgc(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The canonical values when the combination is valid ('Y'), else null ('N'). */
  public BecFields validate(BecFields in) {
    String zone = bgc(in.bgcZoneCode());
    String subzone = bgc(in.bgcSubzoneCode());
    String variant = bgc(in.bgcVariant());
    String phase = bgc(in.bgcPhase());
    String series = bgc(in.becSiteSeriesCd());
    String seriesPhase = bgc(in.becSiteSeriesPhaseCd());
    String seral = bgc(in.becSeral());
    // A NULL zone compares as = '' in the legacy SQL, which never matches: 'N' without a query.
    if (zone == null) return null;
    StringBuilder sql = new StringBuilder("SELECT bct.bgc_zone_code, bct.bgc_subzone_code, bct.variant, bct.phase,"
        + " bss.bec_site_series_cd, bss.site_series_phase_cd, bss.seral FROM the.bec_code_table bct"
        + " LEFT JOIN the.bec_site_series bss ON bct.bgc_zone_code = bss.bgc_zone_code"
        + " AND bct.bgc_subzone_code = bss.bgc_subzone_code"
        + " AND NVL(TRIM(bct.phase), '!') = NVL(TRIM(bss.phase), '!')"
        + " AND NVL(TRIM(bct.variant), '!') = NVL(TRIM(bss.variant), '!') WHERE ROWNUM = 1");
    MapSqlParameterSource p = new MapSqlParameterSource();
    boolean child = false;
    child = level(sql, p, "UPPER(bss.seral)", "TRIM(bss.seral)", "seral", seral, child, false);
    child = level(sql, p, "UPPER(bss.site_series_phase_cd)", "TRIM(bss.site_series_phase_cd)", "ssp", seriesPhase,
        child, true);
    child = level(sql, p, "UPPER(bss.bec_site_series_cd)", "TRIM(bss.bec_site_series_cd)", "ss", series, child, true);
    child = level(sql, p, "UPPER(bct.phase)", "TRIM(bct.phase)", "phase", phase, child, true);
    child = level(sql, p, "UPPER(bct.variant)", "TRIM(bct.variant)", "variant", variant, child, true);
    level(sql, p, "UPPER(bct.bgc_subzone_code)", "TRIM(bct.bgc_subzone_code)", "subzone", subzone, child, true);
    sql.append(" AND UPPER(bct.bgc_zone_code) = :zone");
    p.addValue("zone", zone);
    List<String[]> rows = jdbc.query(sql.toString(), p, (rs, i) -> new String[] {rs.getString(1), rs.getString(2),
        rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)});
    if (rows.isEmpty()) return null;
    String[] r = rows.get(0);
    return new BecFields(trim(r[0]), subzone == null ? in.bgcSubzoneCode() : trim(r[1]),
        variant == null ? in.bgcVariant() : trim(r[2]), phase == null ? in.bgcPhase() : trim(r[3]),
        series == null ? in.becSiteSeriesCd() : trim(r[4]), seriesPhase == null ? in.becSiteSeriesPhaseCd() : trim(r[5]),
        seral == null ? in.becSeral() : trim(r[6]));
  }

  /** One level: entered, compare it; blank under an entered child, require blank (when the level has that rule). */
  private static boolean level(StringBuilder sql, MapSqlParameterSource p, String col, String blankCol, String name,
      String value, boolean child, boolean blankWhenChild) {
    if (value != null) {
      sql.append(" AND ").append(col).append(" = :").append(name);
      p.addValue(name, value);
      return true;
    }
    if (child && blankWhenChild) sql.append(" AND ").append(blankCol).append(" IS NULL");
    return child;
  }

  /** {@code UPPER(TRANSLATE(TRIM(x), CHR(1)||''''||'%', CHR(1)))}: quotes and % removed; '' is NULL. */
  public static String bgc(String s) {
    if (s == null) return null;
    String v = s.trim().replace("'", "").replace("%", "").toUpperCase(Locale.ROOT);
    return v.isEmpty() ? null : v;
  }

  private static String trim(String s) {
    return s == null ? null : s.trim();
  }
}
