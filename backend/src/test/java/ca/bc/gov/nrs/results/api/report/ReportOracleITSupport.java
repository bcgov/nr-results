package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Base for report Oracle ITs (docs/reports.md "Testing a report"): fills a catalogued report with
 * given prompts against the database of {@code src/main/resources/application-local.properties}
 * (TEST, over the VPN; same datasource setup as {@code SqlCheckOracleIT}) and checks it produced
 * something. A report port adds a class like:
 *
 * <pre>
 * class Rdd001OracleIT extends ReportOracleITSupport {
 *   &#64;Test
 *   void fills() {
 *     String csv = csv("RDD001", Map.of("P_ORG_UNIT", List.of("1817"), "P_FROM_DATE", "2020-01-01"));
 *     assertThat(csv.lines()).hasSizeGreaterThan(1);
 *   }
 * }
 * </pre>
 *
 * and runs it with
 * {@code RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Rdd001OracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-<you>}.
 * Without {@code RESULTS_IT_DB=true} the class is skipped. Only the datasource is started (no web,
 * security or schedulers). The produced file is also written to {@code target/reports-it/} (or {@code -Dresults.it.out=<dir>}) to look at.
 * Never print the datasource password.
 */
@SpringBootTest(classes = ReportOracleITSupport.Config.class)
@ActiveProfiles("local")
// As SqlCheckOracleIT: src/test/resources/application.properties sets H2's driver, user and init SQL for
// the unit tests; the local profile replaces the URL but not these, so put back the app's own.
@TestPropertySource(
    properties = {
      "spring.datasource.driver-class-name=oracle.jdbc.OracleDriver",
      "spring.datasource.username=${DATABASE_USER}",
      "spring.datasource.password=${DATABASE_PASSWORD}",
      "spring.datasource.hikari.connection-init-sql=ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,' NLS_DATE_FORMAT = 'YYYY-MM-DD'"
    })
@ExtendWith(ReportOracleITSupport.OnlyWithDatabase.class)
public abstract class ReportOracleITSupport {

  /** Datasource only. */
  @Configuration
  @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
  static class Config {}

  /** Skips the class unless RESULTS_IT_DB=true (inherited by every subclass, unlike @EnabledIf...). */
  public static class OnlyWithDatabase implements ExecutionCondition {
    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
      return "true".equalsIgnoreCase(System.getenv("RESULTS_IT_DB"))
          ? ConditionEvaluationResult.enabled("RESULTS_IT_DB=true")
          : ConditionEvaluationResult.disabled("Oracle IT: set RESULTS_IT_DB=true (needs the VPN and application-local.properties)");
    }
  }

  /** The caller the reports run as: a ministry user unless a test overrides {@link #caller()}. */
  protected static final ReportCaller MINISTRY = new ReportCaller("IDIR\\RESULTS_REPORT_IT", java.util.List.of(), true);

  @Autowired
  protected DataSource dataSource;

  private ReportService service;

  /** The catalog to load; the application's by default. */
  protected String catalogLocation() {
    return ReportCatalog.DEFAULT_LOCATION;
  }

  protected ReportCaller caller() {
    return MINISTRY;
  }

  protected ReportService service() {
    if (service == null) {
      Path work = Path.of(System.getProperty("java.io.tmpdir"), "results-reports-it");
      service = new ReportService(ReportCatalog.load(catalogLocation(), true), dataSource, work.toString(),
          2, 60, 600, false, "");
    }
    return service;
  }

  /** Fills and exports; asserts at least one page; writes the file to {@code target/reports-it/}. */
  protected ReportFile run(String reportId, String format, Map<String, ?> prompts) {
    long start = System.currentTimeMillis();
    ReportFile file = service().run(reportId, format, prompts, caller());
    assertThat(file.pages()).as(reportId + " pages").isPositive();
    assertThat(file.content()).as(reportId + " content").isNotEmpty();
    try {
      Path out = Path.of(System.getProperty("results.it.out", "target"), "reports-it");
      Files.createDirectories(out);
      Files.write(out.resolve(file.filename()), file.content());
      System.out.printf("%s: %d page(s), %d bytes in %d ms -> %s%n", reportId, file.pages(),
          file.content().length, System.currentTimeMillis() - start, out.resolve(file.filename()));
    } catch (java.io.IOException ex) {
      // the file is a convenience only
    }
    return file;
  }

  /** Runs as PDF; at least one page. */
  protected ReportFile pdf(String reportId, Map<String, ?> prompts) {
    ReportFile file = run(reportId, "PDF", prompts);
    assertThat(new String(file.content(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    return file;
  }

  /** Runs as CSV and returns the text (UTF-8). */
  protected String csv(String reportId, Map<String, ?> prompts) {
    return new String(run(reportId, "CSV", prompts).content(), StandardCharsets.UTF_8);
  }
}
