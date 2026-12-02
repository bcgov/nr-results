package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class ReportCatalogTest {

  private static ReportDefinition def(List<ReportPrompt> prompts) {
    return new ReportDefinition("SAMPLE", "t", "g", List.of(ReportFormat.PDF), "SAMPLE.jrxml", List.of(), "x",
        prompts, new ClassPathResource("reports/results-sample/SAMPLE/"));
  }

  @Test
  void validatesPrompts() {
    List<String> problems = ReportCatalog.validate(def(List.of(
        new ReportPrompt("P_A", "A", PromptType.LIST, false, false, null, null),
        new ReportPrompt("P_A", "A again", PromptType.TEXT, true, false, null, null),
        new ReportPrompt("P_USER_ID", "Me", PromptType.TEXT, false, false, null, null),
        new ReportPrompt("P_OP", "Op", PromptType.OPERATOR, false, false, null, "LIKE"),
        new ReportPrompt("P_S", "S", PromptType.LIST, false, false,
            new ReportPrompt.Options("DELETE FROM x", null), null),
        new ReportPrompt("bad name", "B", PromptType.TEXT, false, false, null, null))));
    assertThat(problems).containsExactlyInAnyOrder(
        "LIST prompt P_A needs options.sql or options.values (one of them)",
        "prompt P_A is listed twice",
        "prompt P_A: only a LIST can be multi",
        "prompt P_USER_ID is an engine/JasperReports parameter",
        "prompt P_OP default must be one of = < <= > >=",
        "prompt P_S options.sql must be one SELECT (no ';')",
        "prompt name bad name is not a parameter name");
  }

  @Test
  void validatesFilesAndId() {
    ReportDefinition d = new ReportDefinition("OTHER", "", "g", List.of(), "missing.jrxml", List.of("nope.jrxml"),
        "x", List.of(), new ClassPathResource("reports/results-sample/SAMPLE/"));
    assertThat(ReportCatalog.validate(d)).containsExactlyInAnyOrder(
        "id OTHER must equal its folder name SAMPLE",
        "title is required",
        "formats must list PDF and/or CSV",
        "main missing.jrxml not found in the folder",
        "subreport nope.jrxml not found in the folder");
  }

  @Test
  void skipsUnderscoreFoldersAndFindsIgnoringCase() {
    ReportCatalog catalog = ReportCatalog.load("classpath*:reports/results-sample/*/report.json", true);
    assertThat(catalog.reports()).extracting(ReportDefinition::id).containsExactly("SAMPLE");
    assertThat(catalog.find("sample")).isPresent();
    assertThat(catalog.find(null)).isEmpty();
  }
}
