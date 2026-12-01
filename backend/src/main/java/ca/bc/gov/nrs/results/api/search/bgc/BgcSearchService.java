package ca.bc.gov.nrs.results.api.search.bgc;

import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SIL52 BGC Zone Search: Sil52BgcSearchForm (forceFormats + BecValidatorSet
 * "Search") and RESULTS_52_BGC_SEARCH.GET (nr-mof-db PACKAGE_BODIES
 * V9.00838), as table SQL with bind variables.
 *
 * <p>Quirks kept on purpose (docs/legacy/screens.md "SIL52 BGC Zone Search"):
 * <ul>
 *   <li>{@code bss.EXPIRY_DATE > SYSDATE} has no {@code (+)}, so the outer join to
 *       {@code bec_site_series} is effectively inner: a zone without a current site
 *       series is never listed, and its {@code bct.notes} fallback never shows.</li>
 *   <li>Every criterion is a case-insensitive "contains" match.</li>
 * </ul>
 */
@Service
public class BgcSearchService {

  /** The package's query without its ORDER BY (the caller pages around it). */
  static final String BASE = "SELECT DISTINCT bct.bgc_zone_code, bct.bgc_subzone_code, bct.variant bgc_variant,"
      + " bct.phase bgc_phase, bss.bec_site_series_cd, bss.site_series_phase_cd bec_site_series_phase_cd,"
      + " bss.seral bec_seral, NVL(bss.site_series_description, bct.notes) site_series_desc"
      + " FROM the.bec_code_table bct, the.bec_site_series bss"
      + " WHERE bct.bgc_zone_code = bss.bgc_zone_code(+)"
      + " AND bct.bgc_subzone_code = bss.bgc_subzone_code(+)"
      + " AND NVL(TRIM(bct.phase), '!') = NVL(TRIM(bss.phase(+)), '!')"
      + " AND NVL(TRIM(bct.variant), '!') = NVL(TRIM(bss.variant(+)), '!')"
      + " AND bct.expiry_date > SYSDATE"
      + " AND bss.expiry_date > SYSDATE";

  /** sil_sql.g_escape. */
  static final String ESCAPE = " ESCAPE '\\'";

  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public BgcSearchService(NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.jdbc = jdbc;
    this.messages = messages;
  }

  record Query(String sql, MapSqlParameterSource params) {}

  @Transactional(readOnly = true)
  public PagedResult<BgcSearchRow> search(BecFields request, int page) {
    // DBEntryForm.validate(): forceFormats() first, then the "Search" validators.
    BecFields f = request.formatted();
    Violations v = new Violations();
    f.validateForSearch(v);
    v.throwIfAny();

    Query q = build(f);
    Long total = jdbc.queryForObject("SELECT COUNT(*) FROM (" + q.sql() + ")", q.params(), Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<BgcSearchRow> rows = n == 0 ? List.of() : jdbc.query(
        "SELECT * FROM (" + q.sql() + ")"
            // Legacy order; the notes column is added only to make paging stable.
            + " ORDER BY bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series_cd,"
            + " bec_site_series_phase_cd, bec_seral, site_series_desc"
            + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY",
        q.params().addValue("offset", safePage * PagedResult.LEGACY_PAGE_SIZE)
            .addValue("size", PagedResult.LEGACY_PAGE_SIZE),
        (rs, i) -> new BgcSearchRow(
            // The legacy bean setters trimmed every value (null became "").
            trim(rs.getString("bgc_zone_code")), trim(rs.getString("bgc_subzone_code")),
            trim(rs.getString("bgc_variant")), trim(rs.getString("bgc_phase")),
            trim(rs.getString("bec_site_series_cd")), trim(rs.getString("bec_site_series_phase_cd")),
            trim(rs.getString("bec_seral")), trim(rs.getString("site_series_desc"))));
    // Zero rows: a confirmation, not an error (Sil52BgcSearchAction.handleGet).
    List<UiMessage> msgs = n == 0
        ? List.of(UiMessage.info(messages.getMessage("sil.web.error.usr.noRecord", null, "No records found.",
            Locale.CANADA)))
        : List.of();
    return new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
  }

  /** RESULTS_52_BGC_SEARCH.GET: each criterion as UPPER(col) LIKE '%x%' after strip_like_predicate. */
  static Query build(BecFields f) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    StringBuilder sql = new StringBuilder(BASE);
    contains(sql, p, "bct.bgc_zone_code", "zone", f.bgcZoneCode());
    contains(sql, p, "bct.bgc_subzone_code", "subzone", f.bgcSubzoneCode());
    contains(sql, p, "bct.variant", "variant", f.bgcVariant());
    contains(sql, p, "bct.phase", "phase", f.bgcPhase());
    contains(sql, p, "bss.bec_site_series_cd", "siteSeries", f.becSiteSeriesCd());
    contains(sql, p, "bss.site_series_phase_cd", "siteSeriesPhase", f.becSiteSeriesPhaseCd());
    contains(sql, p, "bss.seral", "seral", f.becSeral());
    return new Query(sql.toString(), p);
  }

  private static void contains(StringBuilder sql, MapSqlParameterSource p, String column, String name, String value) {
    String s = stripLikePredicate(value);
    if (s.isEmpty()) return;
    sql.append(" AND UPPER(").append(column).append(") LIKE '%' || UPPER(:").append(name).append(") || '%'")
        .append(ESCAPE);
    p.addValue(name, s);
  }

  /**
   * sil_sql.strip_like_predicate: TRIM (spaces only), then escape % and _
   * with '\'. Quote doubling is not needed with a bind variable.
   */
  static String stripLikePredicate(String s) {
    if (s == null) return "";
    int b = 0;
    int e = s.length();
    while (b < e && s.charAt(b) == ' ') b++;
    while (e > b && s.charAt(e - 1) == ' ') e--;
    return s.substring(b, e).replace("%", "\\%").replace("_", "\\_");
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }
}
