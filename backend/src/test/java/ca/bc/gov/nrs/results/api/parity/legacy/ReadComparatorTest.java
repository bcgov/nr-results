package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReadComparatorTest {

  record Row(long atuId, String silvBaseCode, String map) {}

  record Milestones(String phDeclaredInd) {}

  record Screen(String trialComment, BigDecimal narArea, Milestones milestones, boolean editEnabled, List<Row> rows,
      List<String> tags) {}

  static Map<String, String> m(String... kv) {
    Map<String, String> out = new LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) out.put(kv[i], kv[i + 1]);
    return out;
  }

  static LegacyResult legacy(Map<String, String> outs, List<Map<String, String>> rows) {
    return new LegacyResult(outs, Map.of("P_RESULTS", rows));
  }

  static ScreenMapping mapping() {
    return ScreenMapping.screen().alias("P_NAR", "narArea").ignoreModern("editEnabled", "tags")
        .list("P_RESULTS", "rows", "atuId").column("P_RESULTS", "ACTIVITY_TREATMENT_UNIT_ID", "atuId");
  }

  @Test
  void flattensServiceResults() {
    ModernResult r = ModernResult.of(new Screen("Yes", new BigDecimal("1.50"), new Milestones("N"), true,
        List.of(new Row(5, "PL", "N")), List.of("a", "b")));
    assertThat(r.scalars()).containsEntry("trialComment", "Yes").containsEntry("narArea", "1.50")
        .containsEntry("milestones.phDeclaredInd", "N").containsEntry("editEnabled", "true")
        .containsEntry("tags", "a, b");
    assertThat(r.list("rows")).containsExactly(m("atuId", "5", "silvBaseCode", "PL", "map", "N"));
    assertThat(ModernResult.of(List.of(new Row(1, "SU", null))).list("")).hasSize(1);
  }

  @Test
  void matchingOutputsGiveNoFindings() {
    LegacyResult l = legacy(m("P_TRIAL_COMMENT", "Yes", "P_NAR", "1.5", "P_PH_DECLARED_IND", "N",
            "P_OPENING_ID", "99", "P_NEW_OPENING_ID", "99", "P_ERROR_MESSAGE", null),
        List.of(m("ACTIVITY_TREATMENT_UNIT_ID", "5", "SILV_BASE_CODE", "PL", "MAP", "N")));
    ModernResult r = ModernResult.of(new Screen("Yes", new BigDecimal("1.5"), new Milestones("N"), true,
        List.of(new Row(5, "PL", "N")), List.of()));
    assertThat(ReadComparator.compare("315", "o", mapping(), l, null, r)).isEmpty();
  }

  @Test
  void reportsValuesFormatsRowsAndUnmappedFields() {
    LegacyResult l = legacy(m("P_TRIAL_COMMENT", "No", "P_NAR", "1.50", "P_PH_DECLARED_IND", "N",
            "P_ONLY_LEGACY", "x"),
        List.of(m("ACTIVITY_TREATMENT_UNIT_ID", "5", "SILV_BASE_CODE", "PL", "MAP", "Y", "SILV_COMMENT", "c"),
            m("ACTIVITY_TREATMENT_UNIT_ID", "6", "SILV_BASE_CODE", "SU", "MAP", "N", "SILV_COMMENT", null)));
    ModernResult r = ModernResult.of(new Screen("Yes", new BigDecimal("1.5"), new Milestones("N"), true,
        List.of(new Row(5, "PL", "N"), new Row(7, "BR", "N")), List.of()));
    List<Finding> f = ReadComparator.compare("315", "o", mapping(), l, null, r);
    assertThat(f).extracting(Finding::location, Finding::kind).contains(
        org.assertj.core.groups.Tuple.tuple("P_TRIAL_COMMENT ~ trialComment", Kind.VALUE),
        org.assertj.core.groups.Tuple.tuple("P_NAR ~ narArea", Kind.FORMAT),
        org.assertj.core.groups.Tuple.tuple("P_ONLY_LEGACY", Kind.UNMAPPED_LEGACY),
        org.assertj.core.groups.Tuple.tuple("P_RESULTS.SILV_COMMENT", Kind.UNMAPPED_LEGACY),
        org.assertj.core.groups.Tuple.tuple("P_RESULTS[atuId=5].map", Kind.VALUE),
        org.assertj.core.groups.Tuple.tuple("P_RESULTS[atuId=6]", Kind.MISSING_ROW),
        org.assertj.core.groups.Tuple.tuple("P_RESULTS[atuId=7]", Kind.EXTRA_ROW));
  }

  @Test
  void reportsOrderSeparately() {
    LegacyResult l = legacy(m(), List.of(m("ACTIVITY_TREATMENT_UNIT_ID", "1"), m("ACTIVITY_TREATMENT_UNIT_ID", "2")));
    ModernResult r = ModernResult.of(Map.of("rows", List.of(Map.of("atuId", 2), Map.of("atuId", 1))));
    List<Finding> f = ReadComparator.compare("315", "o", mapping(), l, null, r);
    assertThat(f).extracting(Finding::kind).containsExactly(Kind.ORDER);
    assertThat(f.get(0).legacy()).isEqualTo("1 ; 2");
    ScreenMapping unordered = ScreenMapping.screen().unorderedList("P_RESULTS", "rows", "atuId")
        .column("P_RESULTS", "ACTIVITY_TREATMENT_UNIT_ID", "atuId");
    assertThat(ReadComparator.compare("x", "o", unordered, l, null, r)).isEmpty();
  }

  @Test
  void comparesErrorOutcomes() {
    ModernResult ok = ModernResult.of(Map.of());
    LegacyResult err = legacy(m("P_ERROR_MESSAGE", "results.error.opening.licensee:;"), List.of());
    ModernResult same = ModernResult.failed(new BusinessRuleException(RuleViolation.error("results.error.opening.licensee")));
    assertThat(ReadComparator.compare("T", "o", mapping(), err, null, same)).isEmpty();
    assertThat(ReadComparator.compare("T", "o", mapping(), err, null, ok)).extracting(Finding::kind)
        .containsExactly(Kind.ERROR);
    LegacyResult warn = legacy(m("P_ERROR_MESSAGE", "results.web.warning.x:~W;"), List.of());
    assertThat(ReadComparator.compare("T", "o", mapping(), warn, null, ok)).isEmpty();
    List<Finding> thrown = ReadComparator.compare("316", "o", mapping(), null,
        new RuntimeException(new SQLException("ORA-01403: no data found")), ok);
    assertThat(thrown).singleElement().satisfies(x -> {
      assertThat(x.kind()).isEqualTo(Kind.ERROR);
      assertThat(x.legacy()).contains("ORA-01403");
      assertThat(x.modern()).isEqualTo("ok");
    });
    ModernResult boom = ModernResult.failed(new IllegalStateException("bad"));
    assertThat(ReadComparator.compare("T", "o", mapping(), legacy(m(), List.of()), null, boom))
        .extracting(Finding::kind).containsExactly(Kind.EXCEPTION);
    assertThat(LegacyResult.errorKeys("a.b:x,y;c.d;e~W;")).containsExactly("a.b", "c.d", "e");
  }

  @Test
  void rowsWithoutKeysPairByContentThenPosition() {
    List<Map<String, String>> l = List.of(m("a", "1", "b", "x"), m("a", "2", "b", "y"), m("a", "2", "b", "y"));
    List<Map<String, String>> r = List.of(m("a", "2", "b", "y"), m("a", "1", "b", "z"), m("a", "2", "b", "y"));
    List<Finding> f = RowMatcher.compare("s", "o", "C", l, r, List.of(), List.of("a", "b"), false);
    assertThat(f).singleElement().satisfies(x -> {
      assertThat(x.kind()).isEqualTo(Kind.VALUE);
      assertThat(x.location()).isEqualTo("C[#1 unmatched].b");
      assertThat(x.legacy()).isEqualTo("x");
      assertThat(x.modern()).isEqualTo("z");
    });
  }
}
