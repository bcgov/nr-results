package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;

/**
 * The guard every report port must pass (docs/reports.md "Adding a report"): every
 * {@code reports/results/<id>/report.json} is valid, every {@code reports/results/**}{@code /*.jrxml}
 * compiles and follows the hard rules (Java expressions, plain SQL, no procedure call, no cursor
 * parameter), and each report's prompts match its main JRXML's parameters. Passes with no reports.
 *
 * <pre>./mvnw -B test -Dtest=ReportTemplatesTest -Dbuild.dir=target-&lt;you&gt;</pre>
 */
class ReportTemplatesTest {

  @TempDir
  Path workDir;

  @Test
  void everyReportDefinitionIsValid() {
    // strict: the first invalid report.json fails with every problem listed
    ReportCatalog catalog = ReportCatalog.load(ReportCatalog.DEFAULT_LOCATION, true);
    assertThat(catalog.reports()).allSatisfy(r -> assertThat(r.folder()).isNotNull());
  }

  @Test
  void everyJrxmlCompilesAndFollowsTheRules() throws Exception {
    Resource[] files = ReportService.resources("classpath*:reports/results/**/*.jrxml");
    assertThat(files).as("the _shared headers at least").isNotEmpty();
    List<String> problems = new ArrayList<>();
    for (Resource file : files) {
      String name = file.getURL().getPath().replaceFirst(".*/reports/results/", "");
      try (InputStream in = file.getInputStream()) {
        JasperReport report = JasperCompileManager.compileReport(in);
        problems.addAll(ReportService.checkTemplate(name, report));
      } catch (Exception ex) {
        problems.add(name + ": " + ex.getMessage());
      }
    }
    assertThat(problems).as("JRXML problems").isEmpty();
  }

  @Test
  void everyReportCompilesWithItsSubreportsAndMatchesItsPrompts() {
    ReportCatalog catalog = ReportCatalog.load(ReportCatalog.DEFAULT_LOCATION, true);
    ReportService service = ReportTestSupport.service(catalog, workDir);
    List<String> problems = new ArrayList<>();
    for (ReportDefinition def : catalog.reports()) {
      try {
        ReportService.check(def, service.compiled(def)).forEach(p -> problems.add(def.id() + ": " + p));
      } catch (RuntimeException ex) {
        problems.add(def.id() + ": " + ex.getMessage() + (ex.getCause() == null ? "" : " / " + ex.getCause().getMessage()));
      }
    }
    assertThat(problems).as("report problems").isEmpty();
  }
}
