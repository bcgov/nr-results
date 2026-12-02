package ca.bc.gov.nrs.results.api.admin.activitycodes;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS510 form validators (Results510ActivityMaintForm.initValidators), docs/legacy/screens.md AD510. */
class Act510RulesTest {

  static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
  static final CodeEntry PL = new CodeEntry("PL", "Planting", "1900-01-01", "9999-12-31");
  static final CodeEntry OLD = new CodeEntry("OL", "Old", "1900-01-01", "2000-01-01");
  static final CodeEntry TECH = new CodeEntry("CA", "Container", "1900-01-01", "9999-12-31");
  static final CodeEntry TECH_OLD = new CodeEntry("XT", "Old tech", "1900-01-01", "2000-01-01");
  static final CodeEntry METH = new CodeEntry("HAND", "Hand", "1900-01-01", "9999-12-31");
  static final CodeEntry HA = new CodeEntry("HA", "Hectares", "1900-01-01", "9999-12-31");
  static final Act510Rules.Lists LISTS = new Act510Rules.Lists(List.of(PL, OLD), List.of(TECH, TECH_OLD),
      List.of(METH), List.of(HA));
  static final Act510SaveRequest NEW = new Act510SaveRequest(null, null, "", "", "", "", "", "", "");

  static Act510SaveRequest req(String base, String tech, String method, String uom, String cost) {
    return new Act510SaveRequest(null, null, base, tech, method, uom, cost, "PL", "");
  }

  static List<RuleViolation> run(Act510SaveRequest r, Act510SaveRequest exempt) {
    Violations v = new Violations();
    Act510Rules.saveRules(v, r, exempt, LISTS, TODAY);
    try {
      v.throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations();
    }
  }

  static List<String> keys(List<RuleViolation> l) {
    return l.stream().map(RuleViolation::key).toList();
  }

  @Test
  void goNeedsABase() {
    assertThat(Act510Rules.goBaseRequired("").key()).isEqualTo("sil.error.usr.required");
    assertThat(Act510Rules.goBaseRequired(null).args()).containsExactly("Base");
    assertThat(Act510Rules.goBaseRequired("PL")).isNull();
  }

  @Test
  void aValidAddPasses() {
    assertThat(run(req("PL", "CA", "HAND", "HA", "12.5"), NEW)).isEmpty();
    assertThat(run(req("PL", "", "", "HA", "0"), NEW)).isEmpty();
  }

  @Test
  void baseUomAndCostAreRequiredInFormOrder() {
    List<RuleViolation> l = run(req("", "", "", "", ""), NEW);
    assertThat(l).extracting(RuleViolation::field)
        .containsExactly("silvBaseCode", "silvActivityMeasureCode", "estimatedUnitCost");
    assertThat(l).extracting(r -> r.args().get(0)).containsExactly("Base", "UOM", "Estimated Unit Cost");
  }

  @Test
  void blankCostIsMandatory() {
    assertThat(keys(run(req("PL", "", "", "HA", "   "), NEW))).containsExactly("sil.error.usr.required");
  }

  @Test
  void methodNeedsTechnique() {
    List<RuleViolation> l = run(req("PL", "", "HAND", "HA", "1"), NEW);
    assertThat(keys(l)).containsExactly("sil.error.usr.mandatory");
    assertThat(l.get(0).args()).containsExactly("Technique", "Method", "entered");
  }

  @Test
  void expiredCodesAreRefusedOnAdd() {
    List<RuleViolation> l = run(req("OL", "XT", "", "HA", "1"), NEW);
    assertThat(keys(l)).containsExactly("sil.web.error.usr.code-expired", "sil.web.error.usr.code-expired");
    assertThat(l.get(0).args()).containsExactly("Base Codes", "OL");
    assertThat(l.get(1).args()).containsExactly("Technique Codes", "XT");
  }

  @Test
  void loadedCodesAreExemptFromExpiry() {
    Act510SaveRequest r = req("OL", "XT", "", "HA", "1");
    assertThat(run(r, r)).isEmpty();
  }

  @Test
  void costRangeAndSign() {
    assertThat(keys(run(req("PL", "", "", "HA", "-1"), NEW))).containsExactly("sil.error.usr.float.negative");
    List<RuleViolation> big = run(req("PL", "", "", "HA", "10000000"), NEW);
    assertThat(keys(big)).containsExactly("sil.error.usr.field.range");
    assertThat(big.get(0).args()).containsExactly("Unit Cost", "0.0", "9999999.99");
    assertThat(run(req("PL", "", "", "HA", "9999999.99"), NEW)).isEmpty();
  }

  @Test
  void nonNumericCostIsRefused() {
    assertThat(keys(run(req("PL", "", "", "HA", "abc"), NEW))).containsExactly("sil.error.usr.numeric.float.type");
    assertThat(keys(run(req("PL", "", "", "HA", "NaN"), NEW))).containsExactly("sil.error.usr.numeric.float.type");
  }

  @Test
  void unknownCodesAreInvalid() {
    List<RuleViolation> l = run(req("ZZ", "", "", "QQ", "1"), NEW);
    assertThat(keys(l)).containsExactly("results.web.error.invalid.value", "results.web.error.invalid.value");
    assertThat(l).extracting(r -> r.args().get(0)).containsExactly("Base", "UOM");
  }

  @Test
  void unitCostIsRoundedToTheColumnScale() {
    assertThat(Act510Rules.unitCost(" 1.005 ")).isEqualByComparingTo(new BigDecimal("1.01"));
    assertThat(Act510Rules.unitCost("x")).isNull();
    assertThat(Act510Rules.unitCost("")).isNull();
  }

  @Test
  void duplicateCombo() {
    assertThat(Act510Rules.duplicateCombo(true).key()).isEqualTo("results.web.usr.database.record.duplicate.combo");
    assertThat(Act510Rules.duplicateCombo(false)).isNull();
  }

  @Test
  void costTextLooksLikeOracle() {
    assertThat(Act510Dao.costText(new BigDecimal("1.50"))).isEqualTo("1.5");
    assertThat(Act510Dao.costText(new BigDecimal("0.50"))).isEqualTo(".5");
    assertThat(Act510Dao.costText(new BigDecimal("100.00"))).isEqualTo("100");
    assertThat(Act510Dao.costText(null)).isEmpty();
  }
}
