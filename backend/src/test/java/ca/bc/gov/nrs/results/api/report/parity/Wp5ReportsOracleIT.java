package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportCaller;
import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP5 reports filled end to end through the engine on TEST (docs/reports.md "WP5 notes"): the catalogued report, its
 * prompts as the Reports page sends them, PDF or CSV.
 *
 * <pre>DATABASE_HOST=142.34.84.58 RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp5ReportsOracleIT -Dtest=none \
 *   -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp5</pre>
 */
class Wp5ReportsOracleIT extends ReportOracleITSupport {

  @Test
  void fiveYearPlanning() {
    // the defaults ("*" = -ALL-) fill in the other required prompts
    pdf("RSLTRPT_5_YR_PLANNING", Map.of("P_ORG", "DKA", "P_DATE_TYPE_FROM", "2020"));
  }

  @Test
  void fiveYearComplete() {
    pdf("RSLTRPT_5_YR_COMPLETE", Map.of("pm_org_unit", List.of("21"), "P_DATE_TYPE_FROM", "2010",
        "P_SILV_FUND_SRCE_CODE_MULTI", List.of("IA", "GFS")));
  }

  @Test
  void recipientSilvicultureAccomplishmentPdfAndCsv() {
    Map<String, Object> prompts = Map.of("pm_org_unit", List.of("21"), "P_INTER_AGENCY_NO", "SU13DKA001");
    pdf("RSLTRPT_REC_SIL_ACC", prompts);
    String csv = csv("RSLTRPT_REC_SIL_ACC_CSV", prompts);
    assertThat(csv.lines().count()).isGreaterThan(100);
    assertThat(csv).contains("SU13DKA001");
  }

  @Test
  void nsrChanges() {
    pdf("CI04", Map.of("pm_org_unit", List.of("1907", "15"), "p_land_status_from_date", "2011-01-01",
        "p_land_status_to_date", "2014-12-31"));
  }

  @Test
  void licenseeCallerRunsTheSameReport() {
    // no WP5 procedure scoped its rows by the caller's clients (see docs/reports.md "WP5 notes")
    ReportCaller licensee = new ReportCaller("BCEID\\WP5_IT", List.of("00115364"), false);
    var file = service().run("CI04", "PDF", Map.of("pm_org_unit", List.of("21"), "p_land_status_from_date",
        "2010-04-01", "p_land_status_to_date", "2013-03-31"), licensee);
    assertThat(file.pages()).isPositive();
  }
}
