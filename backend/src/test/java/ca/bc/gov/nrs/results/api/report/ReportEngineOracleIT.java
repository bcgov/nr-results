package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Smoke test of the engine against Oracle with the ORACLE_SMOKE fixture
 * (src/test/resources/reports/results-oracle-it): the shared header subreport, a $X{IN} on
 * P_USER_CLIENTS and a bound date, filled on the TEST database, PDF and CSV.
 *
 * <pre>RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=ReportEngineOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false</pre>
 */
class ReportEngineOracleIT extends ReportOracleITSupport {

  @Override
  protected String catalogLocation() {
    return "classpath*:reports/results-oracle-it/*/report.json";
  }

  @Override
  protected ReportCaller caller() {
    return new ReportCaller("BCEID\\REPORT_IT", List.of("00000001", "00000002"), false);
  }

  @Test
  void fillsPdfAndCsvOnOracle() {
    pdf("ORACLE_SMOKE", Map.of("P_AS_OF", "2026-01-31"));
    String csv = csv("ORACLE_SMOKE", Map.of("P_AS_OF", "2026-01-31"));
    assertThat(csv).contains("RESULTS Jasper Reports").contains("2026-01-31").contains("BCEID\\REPORT_IT");
  }
}
