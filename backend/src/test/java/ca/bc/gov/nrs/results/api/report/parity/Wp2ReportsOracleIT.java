package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP2 end-to-end fills through the engine (ReportService: prompt conversion, compile, fill, export) on
 * TEST: RDD001-RDD004 (CSV) and the % PAS opening report (PDF and CSV). Skipped unless RESULTS_IT_DB=true.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp2ReportsOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp2</pre>
 */
class Wp2ReportsOracleIT extends ReportOracleITSupport {

  @Test
  void rdd001() {
    String csv = csv("RDD001", Map.of("pm_org_unit", List.of("1827", "1610"), "p_tsb_ind", "N"));
    assertThat(csv.lines().findFirst().orElse("")).startsWith("OPENING_ID,MAPSHEET_GRID");
    assertThat(csv.lines()).hasSizeGreaterThan(5);
  }

  @Test
  void rdd002() {
    String csv = csv("RDD002", Map.of("pm_org_unit", List.of("1619"), "p_milestone_type", "RG", "p_declared_ind", "Y"));
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void rdd003() {
    String csv = csv("RDD003", Map.of("pm_management_unit", "01-U", "p_tsb_ind", "Y", "pm_disturbance", List.of("L"),
        "p_disturbance_start_from_date", "2010-01-01"));
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void rdd004() {
    String csv = csv("RDD004", Map.of("pm_management_unit", List.of("02-U"), "p_activity_type", "Completed",
        "pm_silv_base", List.of("PL"), "pm_silv_fund_source", List.of("IA")));
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }

  @Test
  void pasOpeningPdfAndCsv() {
    Map<String, Object> prompts = Map.of("pm_tso", List.of("*"), "P_PAS", "5",
        "P_DISTURB_START_FROM", "2015-01-01", "P_DISTURB_START_TO", "2015-03-31");
    pdf("RSLTRPT_RSLT_PAS_OPENING", prompts);
    String csv = csv("RSLTRPT_RSLT_PAS_OPENING_CSV", prompts);
    assertThat(csv.lines()).hasSizeGreaterThan(1);
  }
}
