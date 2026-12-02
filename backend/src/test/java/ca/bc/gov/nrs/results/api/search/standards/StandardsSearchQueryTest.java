package ca.bc.gov.nrs.results.api.search.standards;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The SQL reproduces RESULTS_501_STDS_SRCH.GET's clauses, including its quirks. */
class StandardsSearchQueryTest {

  private static StandardsSearchQuery.Criteria crit(Long regimeId, Long fspId, String defaultInd, String preferred,
      String acceptable, String zone) {
    return new StandardsSearchQuery.Criteria(1648L, "00012345", regimeId, "NAME", fspId, defaultInd, "OBJ", "GEO",
        "APP", preferred, acceptable, zone, "", "", "", "", "", "");
  }

  @Test
  void allCriteriaAreAppliedWithBinds() {
    StandardsSearchQuery.Query q = StandardsSearchQuery.build(crit(null, null, "", "", "", "IDF"));
    assertThat(q.sql())
        .startsWith("SELECT DISTINCT sr.standards_regime_id")
        .contains("srou.org_unit_no = :orgUnitNo").contains("src.client_number = :clientNumber")
        .contains("sr.standards_regime_name LIKE '%'||:name||'%'")
        .contains("sr.standards_objective LIKE '%'||:objective||'%'")
        .contains("sr.geographic_description LIKE '%'||:geographic||'%'")
        .contains("sr.standards_regime_status_code = :statusCode")
        .contains("srss.bgc_zone_code LIKE '%'||:bgcZone||'%'")
        .doesNotContain("srss.bgc_subzone_code LIKE").doesNotContain("standards_regime_layer")
        .doesNotContain("mof_default_standard_ind = :defaultInd").doesNotContain(":fspId")
        .doesNotContain("ORDER BY sr.");
    assertThat(q.params().getValue("clientNumber")).isEqualTo("00012345");
  }

  @Test
  void standardsIdIgnoresEverythingButFspAndDefaultIndicator() {
    String sql = StandardsSearchQuery.build(crit(99L, 1234L, "Y", "FD", "PL", "IDF")).sql();
    assertThat(sql).contains("sr.standards_regime_id = :regimeId")
        .contains("tx.fsp_id = :fspId").contains("sr.standards_regime_id = tmp.standards_regime_id")
        .contains("sr.mof_default_standard_ind = :defaultInd")
        .doesNotContain(":orgUnitNo").doesNotContain(":clientNumber").doesNotContain(":name")
        .doesNotContain(":statusCode").doesNotContain("standards_regime_layer").doesNotContain(":bgcZone");
  }

  @Test
  void fspSearchKeepsTheOuterJoinToAllTheRegimesFsps() {
    String sql = StandardsSearchQuery.build(crit(null, 1234L, "", "", "", "")).sql();
    assertThat(sql).contains("sr.standards_regime_id = fsrx.standards_regime_id(+)").contains(", fsrx.fsp_id");
  }

  @Test
  void preferredAndAcceptableShareOneLayer() {
    String sql = StandardsSearchQuery.build(crit(null, null, "", "FD", "PL", "")).sql();
    assertThat(sql).containsOnlyOnce("the.standards_regime_layer srl")
        .contains("srl.standards_regime_layer_id = psrls.standards_regime_layer_id")
        .contains("srl.standards_regime_layer_id = asrls.standards_regime_layer_id")
        .contains("psrls.preferred_ind = 'Y'").contains("asrls.preferred_ind = 'N'");
  }

  @Test
  void bgcColumnIsFirstSiteSeriesAfterTheWhere() {
    String sql = StandardsSearchQuery.build(crit(null, null, "", "", "", "IDF")).sql();
    assertThat(sql).contains("FIRST_VALUE(srss.bgc_zone_code) OVER (PARTITION BY srss.standards_regime_id"
        + " ORDER BY srss.standard_regime_site_series_id)||' '||");
  }

  @Test
  void whitespaceIsAValueLikePlsqlIsNotNull() {
    assertThat(StandardsSearchQuery.has(" ")).isTrue();
    assertThat(StandardsSearchQuery.has("")).isFalse();
    assertThat(StandardsSearchQuery.has(null)).isFalse();
  }
}
