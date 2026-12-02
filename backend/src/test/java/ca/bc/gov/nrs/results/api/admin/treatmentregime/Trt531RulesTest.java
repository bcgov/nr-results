package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** TRDVM TD2-TD10, RESULTS_TREAT_REGIME_ACTIVITY.validate, the c_disturb / ADD_MONTHS date rules. */
class Trt531RulesTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
  private static final List<CodeEntry> NONE = List.of();

  private static List<String> keys(Violations v) {
    try {
      v.throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations().stream().map(RuleViolation::key).toList();
    }
  }

  private static Trt531Rules.ActivityForm form(String offset, String base, String o1, String o2) {
    return new Trt531Rules.ActivityForm(offset, base, "", "", o1, o2, "");
  }

  @Test
  void td2OffsetChain() {
    assertThat(Trt531Rules.offsetChain("x").key()).isEqualTo("sil.error.usr.numeric.int.type");
    assertThat(Trt531Rules.offsetChain("").key()).isEqualTo("sil.error.usr.required");
    assertThat(Trt531Rules.offsetChain("100").args()).containsExactly("Offset", "-9", "99");
    assertThat(Trt531Rules.offsetChain("-10").key()).isEqualTo("sil.error.usr.field.range");
    assertThat(Trt531Rules.offsetChain("-9")).isNull();
    assertThat(Trt531Rules.offsetChain("99")).isNull();
  }

  @Test
  void td3BaseMandatoryAndTd4ObjectivesUniqueIgnoringCase() {
    Violations v = new Violations();
    Trt531Rules.saveRules(v, form("1", "", "fg", "FG"), new Trt531Rules.CodeLists(NONE, NONE, NONE, NONE), null,
        TODAY);
    assertThat(keys(v)).containsExactly("sil.error.usr.required", "sil.error.usr.field.duplicateEntries");
    assertThat(Trt531Rules.objectivesUnique("", "", "FG")).isNull();
  }

  @Test
  void td5ExpiredCodesExemptTheLoadedValue() {
    List<CodeEntry> base = List.of(new CodeEntry("SU", "Survey", "1900-01-01", "2000-01-01"));
    Trt531Rules.CodeLists codes = new Trt531Rules.CodeLists(base, NONE, NONE, NONE);
    Violations added = new Violations();
    Trt531Rules.saveRules(added, form("1", "SU", "", ""), codes, null, TODAY);
    assertThat(keys(added)).containsExactly("sil.web.error.usr.code-expired");
    Violations updated = new Violations();
    Trt531Rules.saveRules(updated, form("1", "SU", "", ""), codes, Map.of("SILV_BASE_CODE", "SU"), TODAY);
    assertThat(keys(updated)).isEmpty();
  }

  @Test
  void packageRulesBaseTechMethodAndObjectives() {
    Violations v = new Violations();
    Trt531Rules.packageRules(v, 5L, form("1", "SU", "A", "B"), (b, tm) -> false, o -> o.equals("A"));
    assertThat(keys(v)).containsExactly("results.web.usr.database.record.atvtyBaseTechMthd",
        "results.web.usr.database.record.BaseObj");
  }

  @Test
  void td6To8RecalculateChain() {
    assertThat(Trt531Rules.recalculateChain(true, "", TODAY).key())
        .isEqualTo("results.web.error.usr.regime.date.error");
    assertThat(Trt531Rules.recalculateChain(false, "", TODAY)).isNull();
    assertThat(Trt531Rules.recalculateChain(true, "2020/01/01", TODAY).key()).isEqualTo("sil.error.usr.date.format");
    assertThat(Trt531Rules.recalculateChain(false, "2026-12-01", TODAY).args())
        .containsExactly("Override Activation Date", "1900-01-01", "2026-11-30");
    assertThat(Trt531Rules.recalculateChain(false, "1899-12-31", TODAY).key()).isEqualTo("sil.error.usr.field.range");
    assertThat(Trt531Rules.recalculateChain(false, "2026-11-30", TODAY)).isNull();
  }

  @Test
  void td9CopyNeedsTheLastRecalculatedDate() {
    assertThat(Trt531Rules.copyChain("2020-01-01", "", TODAY).key())
        .isEqualTo("results.web.error.usr.regime.copy.error");
    assertThat(Trt531Rules.copyChain("2020-01-01", "2020-01-01", TODAY)).isNull();
    assertThat(Trt531Rules.copyChain("", null, TODAY)).isNull();
    assertThat(Trt531Rules.copyChain("2030-01-01", "2030-01-01", TODAY).key()).isEqualTo("sil.error.usr.field.range");
  }

  @Test
  void addMonthsHasOracleMonthEndSemantics() {
    assertThat(Trt531Dates.addMonths(LocalDate.of(2023, 2, 28), 12)).isEqualTo(LocalDate.of(2024, 2, 29));
    assertThat(Trt531Dates.addMonths(LocalDate.of(2024, 2, 29), 12)).isEqualTo(LocalDate.of(2025, 2, 28));
    assertThat(Trt531Dates.addMonths(LocalDate.of(2020, 4, 30), -24)).isEqualTo(LocalDate.of(2018, 4, 30));
    assertThat(Trt531Dates.addMonths(LocalDate.of(2020, 6, 15), 36)).isEqualTo(LocalDate.of(2023, 6, 15));
    assertThat(Trt531Dates.planned(null, 3)).isNull();
  }

  @Test
  void baseDateIsOverrideThenDisturbanceEndThenStart() {
    LocalDate s = LocalDate.of(2020, 1, 1);
    LocalDate e = LocalDate.of(2020, 6, 1);
    LocalDate max = LocalDate.of(2021, 1, 1);
    Trt531Dates.Disturbance withEnd = Trt531Dates.Disturbance.of(e, s, max);
    assertThat(withEnd).isEqualTo(new Trt531Dates.Disturbance(s, e));
    Trt531Dates.Disturbance noEnd = Trt531Dates.Disturbance.of(null, s, max);
    assertThat(noEnd).isEqualTo(new Trt531Dates.Disturbance(max, null));
    assertThat(Trt531Dates.base(TODAY, withEnd)).isEqualTo(TODAY);
    assertThat(Trt531Dates.base(null, withEnd)).isEqualTo(e);
    assertThat(Trt531Dates.base(null, noEnd)).isEqualTo(max);
    assertThat(Trt531Dates.base(null, Trt531Dates.Disturbance.NONE)).isNull();
  }

  @Test
  void unitCostFormatsLikeToChar() {
    assertThat(Trt531Dao.unitCost(null)).isEmpty();
    assertThat(Trt531Dao.unitCost(new BigDecimal("1234.565"))).isEqualTo("$1,234.57");
    assertThat(Trt531Dao.unitCost(new BigDecimal("0.5"))).isEqualTo("$0.50");
  }
}
