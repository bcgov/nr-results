package ca.bc.gov.nrs.results.api.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class LegacyValidatorsTest {

  private static String key(String value) {
    var v = LegacyValidators.date("f", value, "sil.error.usr.date.format.general", "Date From", "YYYY-MM-DD", false);
    return v == null ? null : v.key();
  }

  @Test
  void dateValidatorMatchesLegacyMessages() {
    assertThat(key("")).isNull();
    assertThat(key("2024-02-29")).isNull();
    assertThat(key("2024-2-1")).isEqualTo("sil.error.usr.date.format.general");
    assertThat(key("2024/02/01")).isEqualTo("sil.error.usr.date.format.general");
    assertThat(key("0000-01-01")).isEqualTo("sil.error.usr.date.invalid.year");
    assertThat(key("2024-13-01")).isEqualTo("sil.error.usr.date.invalid.month");
    assertThat(key("2023-02-29")).isEqualTo("sil.error.usr.date.invalid.day");
    assertThat(key(" 2024-01-01 ")).isNull();   // legacy trims
  }

  @Test
  void rangeCompareOnlyWhenBothParse() {
    assertThat(LegacyValidators.dateLessOrEqual("t", "2024-05-02", "2024-05-01", "k", "Date From", "Date To").args())
        .containsExactly("Date From", "Date To", "<=");
    assertThat(LegacyValidators.dateLessOrEqual("t", "2024-05-01", "2024-05-01", "k", "a", "b")).isNull();
    assertThat(LegacyValidators.dateLessOrEqual("t", "bad", "2024-05-01", "k", "a", "b")).isNull();
    assertThat(LegacyValidators.dateLessOrEqual("t", "", "2024-05-01", "k", "a", "b")).isNull();
  }

  @Test
  void integerAndYearRange() {
    assertThat(LegacyValidators.integer("i", "12345678901", "Opening Id", false, true)).isNull();
    assertThat(LegacyValidators.integer("i", "1.5", "Opening Id", false, true).key()).isEqualTo("sil.error.usr.numeric.int.type");
    assertThat(LegacyValidators.integer("i", " 12", "Opening Id", false, true)).isNotNull();   // Long.valueOf rejects spaces
    assertThat(LegacyValidators.yearInRange("d", "1899-12-31", "Date From Year").args())
        .containsExactly("Date From Year", "1900", "2050");
    assertThat(LegacyValidators.yearInRange("d", "2050-12-31", "x")).isNull();
  }

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

  private static String key(RuleViolation v) {
    return v == null ? null : v.key();
  }

  @Test
  void requiredFieldValidatorDoesNotTrim() {
    assertThat(key(LegacyValidators.required("f", "", "Gross Area"))).isEqualTo("sil.error.usr.required");
    assertThat(key(LegacyValidators.required("f", null, "Gross Area"))).isEqualTo("sil.error.usr.required");
    assertThat(LegacyValidators.required("f", " ", "Gross Area")).isNull();
  }

  @Test
  void floatFieldValidator() {
    assertThat(LegacyValidators.floatField("f", "", "Gross Area", false)).isNull();
    assertThat(key(LegacyValidators.floatField("f", " ", "Gross Area", true))).isEqualTo("sil.error.usr.required");
    assertThat(key(LegacyValidators.floatField("f", "abc", "Gross Area", false)))
        .isEqualTo("sil.error.usr.numeric.float.type");
    assertThat(key(LegacyValidators.floatField("f", "+5", "Gross Area", false)))
        .isEqualTo("sil.error.usr.numeric.float.type");
    assertThat(LegacyValidators.floatField("f", "12.5", "Gross Area", false)).isNull();
  }

  @Test
  void floatRangeValidatorRefusesAnyMinusAndShowsJavaDoubles() {
    assertThat(key(LegacyValidators.floatRange("f", "-1", "Gross Area", 0.0, 9999999.9999, false)))
        .isEqualTo("sil.error.usr.float.negative");
    RuleViolation v = LegacyValidators.floatRange("f", "100", "Maximum Allowable Permanent Access", 0.0, 99.9, false);
    assertThat(v.key()).isEqualTo("sil.error.usr.field.range");
    assertThat(v.args()).containsExactly("Maximum Allowable Permanent Access", "0.0", "99.9");
    assertThat(LegacyValidators.floatRange("f", "12345678", "Gross Area", 0.0, 9999999.9999, false).args())
        .containsExactly("Gross Area", "0.0", "9999999.9999");
    assertThat(LegacyValidators.floatRange("f", "abc", "Gross Area", 0.0, 1.0, false)).isNull();
  }

  @Test
  void decimalPlacesValidator() {
    RuleViolation v = LegacyValidators.decimalPlaces("f", "1.12345", "Gross Area",
        "results.web.error.maxDecimalsExceeded", 4);
    assertThat(v.key()).isEqualTo("results.web.error.maxDecimalsExceeded");
    assertThat(v.args()).containsExactly("Gross Area", "4");
    assertThat(LegacyValidators.decimalPlaces("f", "1.1234", "G", "k", 4)).isNull();
    assertThat(LegacyValidators.decimalPlaces("f", "12", "G", "k", 4)).isNull();
    assertThat(LegacyValidators.decimalPlaces("f", "x.12345", "G", "k", 4)).isNull();
  }

  @Test
  void approvalDateValidator() {
    assertThat(key(LegacyValidators.approvalDate("d", "", "Approval Date", true, TODAY)))
        .isEqualTo("sil.error.usr.required");
    RuleViolation format = LegacyValidators.approvalDate("d", "2020/01/01", "Approval Date", true, TODAY);
    assertThat(format.key()).isEqualTo("sil.error.usr.date.format");
    assertThat(format.args()).containsExactly("Approval Date", "YYYY-MM-DD");
    assertThat(key(LegacyValidators.approvalDate("d", "2020-13-01", "Approval Date", true, TODAY)))
        .isEqualTo("sil.error.usr.date.invalid.month");
    assertThat(key(LegacyValidators.approvalDate("d", "2020-02-30", "Approval Date", true, TODAY)))
        .isEqualTo("sil.error.usr.date.invalid.day");
    assertThat(key(LegacyValidators.approvalDate("d", "2026-12-01", "Approval Date", true, TODAY)))
        .isEqualTo("results.error.usr.approval.date.late");
    assertThat(LegacyValidators.approvalDate("d", "2026-11-30", "Approval Date", true, TODAY)).isNull();
    assertThat(key(LegacyValidators.approvalDate("d", "1899-12-31", "Approval Date", true, TODAY)))
        .isEqualTo("results.error.usr.approval.date.early");
  }

  @Test
  void codeExpiryValidatorExemptsTheLoadedValue() {
    List<CodeEntry> codes = List.of(new CodeEntry("OLD", "Old", "1900-01-01", "2020-01-01"),
        new CodeEntry("NEW", "New", "1900-01-01", "9999-12-31"),
        new CodeEntry("FUT", "Future", "2027-01-01", "9999-12-31"));
    RuleViolation v = LegacyValidators.codeExpiry("c", "OLD", "SP1", "", codes, TODAY);
    assertThat(v.key()).isEqualTo("sil.web.error.usr.code-expired");
    assertThat(v.args()).containsExactly("SP1", "OLD");
    assertThat(LegacyValidators.codeExpiry("c", "OLD", "SP1", "OLD", codes, TODAY)).isNull();
    assertThat(LegacyValidators.codeExpiry("c", "NEW", "SP1", "", codes, TODAY)).isNull();
    assertThat(key(LegacyValidators.codeExpiry("c", "FUT", "SP1", "", codes, TODAY)))
        .isEqualTo("sil.web.error.usr.code-expired");
  }

  @Test
  void codeIsValidUpToButNotOnItsExpiryDay() {
    assertThat(LegacyValidators.isValid(new CodeEntry("A", "a", "2026-11-30", "2026-12-01"), TODAY)).isTrue();
    assertThat(LegacyValidators.isValid(new CodeEntry("A", "a", "1900-01-01", "2026-11-30"), TODAY)).isFalse();
  }

  // ── moved from opening/stocking/{amend/Amd312FormRules, edit/Su311FormRules} ──

  @Test
  void alphaNumericTrimsAndAcceptsBlankOrNull() {
    assertThat(LegacyValidators.alphaNumeric("f", " A1 ", "SU")).isNull();
    assertThat(LegacyValidators.alphaNumeric("f", null, "SU")).isNull();
    RuleViolation v = LegacyValidators.alphaNumeric("f", "A-1", "SU");
    assertThat(v.key()).isEqualTo("sil.error.usr.field.notAlphaNumeric");
    assertThat(v.args()).containsExactly("SU");
  }

  @Test
  void integerLimitsIgnoresBlankAndUnparsable() {
    assertThat(LegacyValidators.integerLimits("f", " ", "T", 0, 99999)).isNull();
    assertThat(LegacyValidators.integerLimits("f", "1.5", "T", 0, 99999)).isNull();
    assertThat(LegacyValidators.integerLimits("f", "99999", "T", 0, 99999)).isNull();
    RuleViolation v = LegacyValidators.integerLimits("f", "100000", "T", 0, 99999);
    assertThat(v.key()).isEqualTo("sil.error.usr.field.range");
    assertThat(v.args()).containsExactly("T", "0", "99999");
  }

  @Test
  void greaterOrEqualOnlyWithBothNumbers() {
    assertThat(LegacyValidators.greaterOrEqual("f", "5", "5", "Late", "Early")).isNull();
    assertThat(LegacyValidators.greaterOrEqual("f", "", "1", "Late", "Early")).isNull();
    assertThat(LegacyValidators.greaterOrEqual("f", "x", "1", "Late", "Early")).isNull();
    RuleViolation v = LegacyValidators.greaterOrEqual("f", " 6 ", "5", "Late", "Early");
    assertThat(v.key()).isEqualTo("sil.error.usr.field.greaterthanOrEqual");
    assertThat(v.args()).containsExactly("Late", "Early");
  }

  @Test
  void andFieldsAllOrNone() {
    assertThat(LegacyValidators.andFields("f", List.of("", ""), List.of("A", "B"), "k")).isNull();
    assertThat(LegacyValidators.andFields("f", List.of("1", "M"), List.of("A", "B"), "k")).isNull();
    RuleViolation two = LegacyValidators.andFields("f", List.of("1", ""), List.of("A", "B"), "k");
    assertThat(two.key()).isEqualTo("k");
    assertThat(two.args()).containsExactly("A, and B");
    RuleViolation three = LegacyValidators.andFields("f", Arrays.asList("1", null, "x"), List.of("A", "B", "C"), "k");
    assertThat(three.key()).isEqualTo("sil.error.usr.required.field.multi");
    assertThat(three.args()).containsExactly("A, B, and C");
  }
}
