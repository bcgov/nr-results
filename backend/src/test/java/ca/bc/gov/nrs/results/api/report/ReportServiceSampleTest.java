package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.exception.ReportNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End to end through the engine with the test-only SAMPLE report (src/test/resources/reports/results-sample):
 * catalog, compile with a report subreport and the _shared header, prompt conversion, fill on H2,
 * PDF and CSV export.
 */
class ReportServiceSampleTest {

  static final ReportCatalog CATALOG = ReportCatalog.load("classpath*:reports/results-sample/*/report.json", true);
  static final ReportCaller LICENSEE = new ReportCaller("BCEID\\SOMEONE", List.of("00012345"), false);
  static final ReportCaller MINISTRY = new ReportCaller("IDIR\\JSMITH", List.of(), true);

  @TempDir
  Path workDir;

  ReportService service;

  @BeforeEach
  void setUp() {
    service = ReportTestSupport.service(CATALOG, workDir);
  }

  @Test
  void sampleIsValidAndMatchesItsTemplate() {
    ReportDefinition def = service.definition("sample");
    assertThat(def.id()).isEqualTo("SAMPLE");
    assertThat(ReportService.check(def, service.compiled(def))).isEmpty();
    assertThat(Files.exists(workDir.resolve("SAMPLE/RSLTRPT_HEADER_landscape.jasper"))).isTrue();
    assertThat(Files.exists(workDir.resolve("SAMPLE/SAMPLE_SUB.jasper"))).isTrue();
    assertThat(Files.exists(workDir.resolve("_images/BC_Govt_Logo.png"))).isTrue();
  }

  @Test
  void runsToPdf() {
    ReportFile pdf = service.run("SAMPLE", "pdf", Map.of("P_TITLE", "Sample"), MINISTRY);
    assertThat(pdf.filename()).isEqualTo("SAMPLE.pdf");
    assertThat(pdf.mediaType()).isEqualTo("application/pdf");
    assertThat(pdf.pages()).isEqualTo(1);
    assertThat(new String(pdf.content(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
  }

  @Test
  void runsToCsvWithEveryPromptType() {
    Map<String, Object> prompts = new HashMap<>();
    prompts.put("P_TITLE", "Sample");
    prompts.put("P_ROWS", List.of("2", "3", 4));
    prompts.put("P_OP", ">");
    prompts.put("P_MIN", 2);
    prompts.put("P_AS_OF", "2026-11-30");
    prompts.put("P_COMMENTS", "Y");
    prompts.put("P_FLAG", "Y");
    prompts.put("p_dist_num", "1817"); // not a prompt of this report: ignored, as legacy URL extras
    String csv = new String(service.run("SAMPLE", "CSV", prompts, LICENSEE).content(), StandardCharsets.UTF_8);
    assertThat(csv)
        .contains("RESULTS Jasper Reports")
        .contains("Sample for BCEID\\SOMEONE [00012345]")
        .contains("Comments Y, flag true, as of 2026-11-30")
        .contains("Subreport of Sample: 5 rows in range");
    // rows 2,3,4 filtered by "> 2"
    assertThat(csv.lines().filter(l -> l.matches("\\d+,"))).as(csv).containsExactly("3,", "4,");
  }

  @Test
  void defaultsApplyAndFormatDefaultsToTheFirst() {
    ReportFile file = service.run("SAMPLE", null, Map.of("P_TITLE", "x"), MINISTRY);
    assertThat(file.filename()).isEqualTo("SAMPLE.pdf");
  }

  @Test
  void refusesMissingRequiredAndBadValuesTogether() {
    Map<String, Object> prompts = Map.of("P_OP", "; DROP", "P_MIN", "abc", "P_AS_OF", "30/11/2026",
        "P_COMMENTS", "X");
    assertThatThrownBy(() -> service.run("SAMPLE", "PDF", prompts, MINISTRY))
        .isInstanceOfSatisfying(ReportPromptException.class, ex -> assertThat(ex.getViolations())
            .extracting(v -> v.field() + " " + v.key() + " " + v.args())
            .containsExactlyInAnyOrder(
                "P_TITLE sil.error.usr.isrequired [Title]",
                "P_OP sil.error.usr.invalid.value [Row Operator]",
                "P_MIN sil.error.usr.numeric.float.type [Row Number]",
                "P_AS_OF sil.error.usr.date.format.general [As Of Date (YYYY-MM-DD), YYYY-MM-DD]",
                "P_COMMENTS sil.error.usr.invalid.value [Include Comments Ind]"));
  }

  @Test
  void refusesAFormatTheReportDoesNotOffer() {
    assertThatThrownBy(() -> service.run("SAMPLE", "XLSX", Map.of("P_TITLE", "x"), MINISTRY))
        .isInstanceOf(ReportPromptException.class);
  }

  @Test
  void unknownReport() {
    assertThatThrownBy(() -> service.run("NOPE", "PDF", Map.of(), MINISTRY))
        .isInstanceOf(ReportNotFoundException.class);
  }

  @Test
  void optionsFromSqlStaticListsAndOperators() {
    assertThat(service.options("SAMPLE", "P_ROWS")).hasSize(5).first()
        .isEqualTo(new PromptOption("1", "Row 1"));
    assertThat(service.options("SAMPLE", "P_COMMENTS"))
        .containsExactly(new PromptOption("Y", "Yes"), new PromptOption("N", "No"));
    assertThat(service.options("SAMPLE", "P_OP")).extracting(PromptOption::value)
        .containsExactly(">", ">=", "=", "<=", "<");
    assertThatThrownBy(() -> service.options("SAMPLE", "P_NOPE")).isInstanceOf(ReportNotFoundException.class);
  }

  @Test
  void identityAndDirectoriesAreEngineSupplied() {
    ReportDefinition def = service.definition("SAMPLE");
    Map<String, Object> p = service.engineParameters(def, service.compiled(def), LICENSEE);
    assertThat(p).containsEntry("P_USER_ID", "BCEID\\SOMEONE")
        .containsEntry("P_USER_CLIENTS", List.of("00012345"))
        .containsEntry("P_IS_MINISTRY", false)
        .containsEntry("SUBREPORT_EXT", ".jasper")
        .doesNotContainKey("P_MAPVIEW_URL"); // only for reports that declare it
    assertThat((String) p.get("SUBREPORT_DIR")).endsWith("SAMPLE" + java.io.File.separator);
    assertThat(service.mapviewUrl()).isEqualTo("https://mapview.example/?a=1");
  }
}
