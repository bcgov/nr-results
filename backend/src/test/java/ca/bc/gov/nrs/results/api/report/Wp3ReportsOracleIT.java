package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP3 reports filled end to end on TEST through the engine (docs/reports.md "WP3 notes"); the row-level
 * comparison with the legacy procedures is {@code parity.Wp3ReportParityOracleIT}. Skipped unless
 * RESULTS_IT_DB=true.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp3ReportsOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp3</pre>
 */
class Wp3ReportsOracleIT extends ReportOracleITSupport {

  @Test
  void rdd005PlantingCsv() {
    String csv = csv("RDD005", Map.of("p_license_number", "TFL55", "pm_genetic_class", List.of("A", "B")));
    assertThat(csv.lines().findFirst().orElseThrow()).startsWith("ACTIVITY_TREATMENT_UNIT_ID,");
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void rdd006ForestCoverInventoryCsv() {
    String csv = csv("RDD006", Map.of("p_license_number", "TFL55", "pm_layer", List.of("I0"),
        "p_site_index_operator", ">=", "p_site_index_value", "10"));
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void rdd007ForestCoverSilvicultureCsv() {
    String csv = csv("RDD007", Map.of("p_license_number", "TFL55", "pm_silv_layer", List.of("S0"),
        "p_well_spaced_stems_operator", ">", "p_well_spaced_stems_per_ha", "0"));
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void rdd008TreeSpeciesCsv() {
    String csv = csv("RDD008", Map.of("p_license_number", "TFL55"));
    assertThat(csv.lines().findFirst().orElseThrow()).startsWith("FOREST_COVER_ID,FOREST_COVER_LAYER_ID,");
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void fgObligationsPdf() {
    pdf("RSLTRPT_RSLT_FG_OBLIG", Map.of("pm_org_unit", List.of("1902"), "P_DISTURB_START_DATE", "1990-01-01"));
    pdf("RSLTRPT_RSLT_FG_OBLIG", Map.of());
  }
}
