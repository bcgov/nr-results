package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.parity.legacy.ProcSignature.Kind;
import ca.bc.gov.nrs.results.api.parity.legacy.ProcSignature.Mode;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ProcSignatureTest {

  @Test
  void parsesSectionsKindsAndModes() {
    Map<String, ProcSignature> procs = ProcSignature.parse("pkg", """
        # comment
        [MAINLINE]
        P_ACTION VARCHAR INOUT
        P_RESULTS CURSOR INOUT
        [get]
        P_T STRUCT:THE.RESULTS_TOMBSTONE_OBJ INOUT
        P_A ARRAY:THE.RESULTS_PLANTING_STOCK_VAR OUT
        p_n NUMBER in
        """);
    assertThat(procs).containsOnlyKeys("MAINLINE", "GET");
    ProcSignature get = procs.get("GET");
    assertThat(get.pkg()).isEqualTo("PKG");
    assertThat(get.params()).extracting(ProcSignature.Param::kind).containsExactly(Kind.STRUCT, Kind.ARRAY, Kind.NUMBER);
    assertThat(get.params().get(0).typeName()).isEqualTo("THE.RESULTS_TOMBSTONE_OBJ");
    assertThat(get.params().get(1).mode()).isEqualTo(Mode.OUT);
    assertThat(get.params().get(2).name()).isEqualTo("P_N");
    assertThat(get.params().get(2).in()).isTrue();
    assertThat(get.params().get(2).out()).isFalse();
    assertThat(procs.get("MAINLINE").callSql()).isEqualTo("{call THE.PKG.MAINLINE(?,?)}");
  }

  @Test
  void rejectsMalformedFiles() {
    assertThatThrownBy(() -> ProcSignature.parse("p", "P_X VARCHAR IN")).hasMessageContaining("before [PROCEDURE]");
    assertThatThrownBy(() -> ProcSignature.parse("p", "[M]\nP_X VARCHAR")).hasMessageContaining("NAME KIND MODE");
    assertThatThrownBy(() -> ProcSignature.parse("p", "[M]\nP_X STRUCT IN")).hasMessageContaining("type name");
    assertThatThrownBy(() -> ProcSignature.parse("p", "[M]\nP_X VARCHAR IN\nP_X VARCHAR IN"))
        .hasMessageContaining("duplicate");
  }

  @Test
  void everyParameterFileParses() throws IOException, URISyntaxException {
    Path dir = Path.of(ProcSignatureTest.class.getClassLoader().getResource("parity/legacy-procs").toURI());
    try (Stream<Path> files = Files.list(dir)) {
      List<Path> all = files.filter(f -> f.toString().endsWith(".txt")).toList();
      assertThat(all).hasSizeGreaterThan(50);
      for (Path f : all) {
        String pkg = f.getFileName().toString().replace(".txt", "");
        assertThat(ProcSignature.parse(pkg, Files.readString(f, StandardCharsets.UTF_8))).as(pkg).isNotEmpty();
      }
    }
  }

  @Test
  void theCallsTheParityTestsMakeHaveParameterFiles() {
    Set<String> seen = new HashSet<>();
    for (String[] pp : new String[][] {
        {"RESULTS_TOMBSTONE", "MAINLINE"}, {"RESULTS_301_OPENING_INQUIRY", "MAINLINE"},
        {"RESULTS_305_MULTI_TENURE", "MAINLINE"}, {"RESULTS_310_STOCKING_STDS", "MAINLINE"},
        {"RESULTS_310_SUB_LAYER", "MAINLINE"}, {"RESULTS_313_STOCKING_STD_HIS", "GET"},
        {"RESULTS_315_ACTIVITIES", "MAINLINE"}, {"RESULTS_316_DISTURB_RSLTS", "MAINLINE"},
        {"RESULTS_317_MNT_ACT_RSLTS", "GET"}, {"RESULTS_317_MNT_ACT_RSLTS", "SAVE"},
        {"RESULTS_320_FOREST_COV_SUMM", "MAINLINE"}, {"RESULTS_321_OPEN_FOREST_COV", "MAINLINE"},
        {"RESULTS_321_SUB_LAYER", "MAINLINE"}, {"RESULTS_321_SUB_SPECIES", "MAINLINE"},
        {"RESULTS_321_SUB_DAMAGE_AGENT", "MAINLINE"}, {"RESULTS_321_SUB_NON_MAPPED", "MAINLINE"},
        {"RESULTS_325_MILESTONES", "MAINLINE"}, {"RESULTS_329_FOREST_COVER_HIST", "MAINLINE"},
        {"RESULTS_330_LAND_STATUS", "MAINLINE"}, {"RESULTS_401_ATTACHMENTS", "MAINLINE"},
        {"RESULTS_521_OPENING_PROJ_LIST", "GET"}, {"RESULTS_610_EVENT_TRACK_HIST", "MAINLINE"},
        {"RESULTS_615_EVENT_TRACK_DET", "MAINLINE"}, {"RESULTS_201_INBOX_SRCH", "MAINLINE"},
        {"RESULTS_501_STDS_SRCH", "MAINLINE"}, {"RESULTS_132_COMMENT_EDITOR", "MAINLINE"}}) {
      ProcSignature s = ProcSignature.load(pp[0], pp[1]);
      assertThat(s.params()).as(pp[0]).isNotEmpty();
      seen.add(pp[0]);
    }
    assertThat(seen).hasSize(25);
  }

  @Test
  void tombstoneMainlineHasTheParametersOfTheSpec() {
    // P_ACTION, the 38 tombstone values (20 current, 13 new, 5 user) and P_ERROR_MESSAGE, as in the package spec
    ProcSignature t = ProcSignature.load("RESULTS_TOMBSTONE", "MAINLINE");
    assertThat(t.params()).hasSize(40);
    assertThat(t.params().get(0).name()).isEqualTo("P_ACTION");
    assertThat(t.params().get(39).name()).isEqualTo("P_ERROR_MESSAGE");
    ProcSignature get317 = ProcSignature.load("RESULTS_317_MNT_ACT_RSLTS", "GET");
    assertThat(get317.params().get(0).kind()).isEqualTo(Kind.STRUCT);
    assertThat(get317.has("P_PLANTING_STOCK_ARRAY")).isTrue();
  }

  @Test
  void screenAndScenarioIdsAreUnique() {
    List<String> screens = ReadScreens.all().stream().map(ReadScreen::id).toList();
    assertThat(screens).doesNotHaveDuplicates();
    List<String> scenarios = WriteScenarios.all().stream().map(WriteScenario::id).toList();
    assertThat(scenarios).doesNotHaveDuplicates().hasSizeBetween(3, 10);
  }
}
