package ca.bc.gov.nrs.results.api.search.bgc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** SIL52: Sil52BgcSearchForm rules and RESULTS_52_BGC_SEARCH.GET (V9.00838). */
class BgcSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final BgcSearchService service = new BgcSearchService(jdbc, new StaticMessageSource());

  private static BecFields bec(String zone, String subzone, String variant, String phase, String series,
      String seriesPhase, String seral) {
    return new BecFields(zone, subzone, variant, phase, series, seriesPhase, seral);
  }

  private static List<String> keys(BusinessRuleException e) {
    return e.getViolations().stream().map(RuleViolation::key).toList();
  }

  @Test
  void alphaNumericChainReportsOnlyTheFirstFailure() {
    // BecValidatorSet "Search": one addValidatorChain, so one error for the 7 fields.
    assertThatThrownBy(() -> service.search(bec("ID-F", "d_", "", "", "0%", "", ""), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(keys(e)).containsExactly("sil.error.usr.field.notAlphaNumeric");
          assertThat(e.getViolations().get(0).args()).containsExactly("BGC Zone");
        });
    assertThatThrownBy(() -> service.search(bec("", "", "", "", "", "", "a b"), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).args()).containsExactly("Seral"));
  }

  @Test
  void bgcFieldsMustBeEnteredLeftToRight() {
    for (BecFields b : List.of(bec("", "dk", "", "", "", "", ""), bec("IDF", "", "1", "", "", "", ""),
        bec("", "", "", "a", "", "", ""))) {
      assertThatThrownBy(() -> service.search(b, 0))
          .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
            assertThat(keys(e)).containsExactly("results.error.usr.bgc.partial.entry");
            assertThat(e.getViolations().get(0).args()).containsExactly("BGC Fields");
          });
    }
  }

  @Test
  void alphaNumericAndLeftToRightBothReport() {
    assertThatThrownBy(() -> service.search(bec("", "d-k", "", "", "", "", ""), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(keys(e))
            .containsExactly("sil.error.usr.field.notAlphaNumeric", "results.error.usr.bgc.partial.entry"));
  }

  @Test
  void noCriteriaListsEverythingCurrent() {
    // No "at least one criterion" rule on SIL52.
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    var result = service.search(bec("", "", "", "", "", "", ""), 0);
    assertThat(result.messages()).extracting(UiMessage::kind).containsExactly(UiMessage.Kind.INFO);
    verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
  }

  @Test
  void criteriaAreFormattedThenContainsMatches() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    service.search(bec(" idf ", "DK", "1", "", "01", "", ""), 0);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).queryForObject(sql.capture(), p.capture(), eq(Long.class));
    assertThat(sql.getValue())
        .contains("UPPER(bct.bgc_zone_code) LIKE '%' || UPPER(:zone) || '%' ESCAPE '\\'")
        .contains("UPPER(bct.bgc_subzone_code) LIKE '%' || UPPER(:subzone) || '%' ESCAPE '\\'")
        .contains("UPPER(bct.variant) LIKE")
        .contains("UPPER(bss.bec_site_series_cd) LIKE")
        .doesNotContain(":phase").doesNotContain(":seral").doesNotContain(":siteSeriesPhase");
    // forceFormats: zone upper, subzone lower (the LIKE upper-cases both sides anyway)
    assertThat(p.getValue().getValue("zone")).isEqualTo("IDF");
    assertThat(p.getValue().getValue("subzone")).isEqualTo("dk");
  }

  @Test
  void expiredSiteSeriesFilterTurnsTheOuterJoinInner() {
    // Legacy quirk (plsql-catalog): no (+) on bss.EXPIRY_DATE.
    String sql = BgcSearchService.build(bec("", "", "", "", "", "", "")).sql();
    assertThat(sql).contains("bct.bgc_zone_code = bss.bgc_zone_code(+)")
        .contains("NVL(TRIM(bct.phase), '!') = NVL(TRIM(bss.phase(+)), '!')")
        .contains("AND bct.expiry_date > SYSDATE AND bss.expiry_date > SYSDATE")
        .contains("NVL(bss.site_series_description, bct.notes) site_series_desc");
  }

  @Test
  void stripLikePredicateTrimsAndEscapesWildcards() {
    assertThat(BgcSearchService.stripLikePredicate("  a%b_c ")).isEqualTo("a\\%b\\_c");
    assertThat(BgcSearchService.stripLikePredicate("   ")).isEmpty();
  }

  @Test
  void rowsArePagedFiftyAtATimeInLegacyOrder() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(120L);
    when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
    var result = service.search(bec("IDF", "", "", "", "", "", ""), 2);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).query(sql.capture(), p.capture(), any(RowMapper.class));
    assertThat(sql.getValue()).contains("ORDER BY bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase,"
        + " bec_site_series_cd, bec_site_series_phase_cd, bec_seral");
    assertThat(p.getValue().getValue("offset")).isEqualTo(100);
    assertThat(result.totalElements()).isEqualTo(120);
    assertThat(result.messages()).isEmpty();
  }
}
