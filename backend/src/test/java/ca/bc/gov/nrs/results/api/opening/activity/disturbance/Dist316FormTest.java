package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Results316DisturbRsltsForm "Save" validators, one test per validator (legacy registration order). */
class Dist316FormTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

  static Dist316SaveRequest req(String start, String end, String area, String code, String system, String done) {
    return new Dist316SaveRequest(null, null, 3L, " lic ", system, "", "", start, end, area, " a1 ", " 1 ", " b1 ",
        code, done);
  }

  private static List<RuleViolation> run(Dist316SaveRequest r) {
    return run(r, List.of());
  }

  private static List<RuleViolation> run(Dist316SaveRequest r, List<CodeEntry> codes) {
    try {
      Dist316Form.validate(Dist316Form.of(r, ""), Dist316Form.Loaded.NONE, k -> codes, TODAY).throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations();
    }
  }

  private static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  @Test
  void forceFormatsTrimsAndUpperCasesTheTenureAndUncheckedIsN() {
    Dist316Form.Values v = Dist316Form.of(req("2020-01-01", "", "1", "B", "", null), "");
    assertThat(v.drForestFileId()).isEqualTo("A1");
    assertThat(v.drCutBlockId()).isEqualTo("B1");
    assertThat(v.activityLicenseeId()).isEqualTo("lic");
    assertThat(v.disturbanceCompletedInd()).isEqualTo("N");
  }

  @Test
  void validInputPasses() {
    assertThat(run(req("2020-01-01", "2020-02-01", "12.5", "B", "", "Y"))).isEmpty();
  }

  @Test
  void requiredStartAreaAndCode() {
    List<RuleViolation> v = run(req("", "", "", "", "", "N"));
    assertThat(keys(v)).containsExactly("sil.error.usr.required", "sil.error.usr.required", "sil.error.usr.required");
    assertThat(v.get(0).args()).containsExactly("Disturbance Start Date");
    assertThat(v.get(1).args()).containsExactly("Disturbance Area");
    assertThat(v.get(2).args()).containsExactly("Disturbance Code");
  }

  @Test
  void dateFormatComesFirst() {
    assertThat(run(req("2020/01/01", "", "1", "B", "", "N")).get(0).key()).isEqualTo("sil.error.usr.date.format");
  }

  @Test
  void startAfterEndIsAStringComparison() {
    List<RuleViolation> v = run(req("2020-02-01", "2020-01-01", "1", "B", "", "N"));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.field.lessthanequal");
    assertThat(v.get(0).args()).containsExactly("Disturbance Start Date", "Disturbance End Date");
  }

  @Test
  void yearOutside1900To2050() {
    assertThat(keys(run(req("1899-01-01", "", "1", "B", "", "N")))).contains("sil.error.usr.field.range");
  }

  @Test
  void areaDecimalsNumericMaxAndGreaterThanZero() {
    assertThat(keys(run(req("2020-01-01", "", "1.25", "B", "", "N"))))
        .containsExactly("results.web.error.user.decimal_places");
    assertThat(keys(run(req("2020-01-01", "", "abc", "B", "", "N"))))
        .containsExactly("sil.error.usr.numeric.float.type");
    assertThat(keys(run(req("2020-01-01", "", "1000000000", "B", "", "N"))))
        .containsExactly("sil.error.usr.field.lessthanequal");
    List<RuleViolation> zero = run(req("2020-01-01", "", "0", "B", "", "N"));
    assertThat(keys(zero)).containsExactly("sil.error.usr.field.greaterthan");
    assertThat(zero.get(0).args()).containsExactly("Disturbance Area", "0");
  }

  @Test
  void datesNotAfterToday() {
    List<RuleViolation> v = run(req("2026-12-01", "2026-12-02", "1", "B", "", "N"));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.field.lessthanequal",
        "sil.error.usr.field.lessthanequal");
    assertThat(v.get(0).args()).containsExactly("Disturbance Start Date", "Today's Date");
    assertThat(v.get(1).args()).containsExactly("Disturbance End Date", "Today's Date");
  }

  @Test
  void expiredCodeUnlessItIsTheLoadedValue() {
    List<CodeEntry> expired = List.of(new CodeEntry("B", "Burn", "1900-01-01", "2000-01-01"));
    assertThat(keys(run(req("2020-01-01", "", "1", "B", "", "N"), expired)))
        .containsExactly("sil.web.error.usr.code-expired");
    Dist316Form.Loaded loaded = new Dist316Form.Loaded("", "", "", "", "B");
    assertThat(Dist316Form.validate(Dist316Form.of(req("2020-01-01", "", "1", "B", "", "N"), ""), loaded,
        k -> expired, TODAY).isEmpty()).isTrue();
  }

  @Test
  void loggedOrSalvageNeedASystemOtherCodesMustNotHaveOne() {
    assertThat(keys(run(req("2020-01-01", "", "1", "L", "", "N"))))
        .containsExactly(Dist316Form.SYSTEM_REQUIRED);
    assertThat(keys(run(req("2020-01-01", "", "1", "B", "CC", "N"))))
        .containsExactly(Dist316Form.SYSTEM_NOT_REQUIRED);
    assertThat(keys(run(req("2020-01-01", "", "1", "S", "CC", "N")))).isEmpty();
  }

  @Test
  void completedNeedsAnEndDate() {
    assertThat(keys(run(req("2020-01-01", "", "1", "B", "", "Y"))))
        .containsExactly(Dist316Form.END_DATE_MANDATORY);
  }

  @Test
  void throwIfAnyCarriesAllErrors() {
    assertThatThrownBy(() -> Dist316Form.validate(Dist316Form.of(req("", "", "", "", "", "Y"), ""),
        Dist316Form.Loaded.NONE, k -> List.of(), TODAY).throwIfAny()).isInstanceOf(BusinessRuleException.class);
  }
}
