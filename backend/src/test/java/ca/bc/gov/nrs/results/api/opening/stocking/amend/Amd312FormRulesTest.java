package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuSaveRequest;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Results312SsAmendRqstForm.initValidators, per validator (labels and order as legacy). */
class Amd312FormRulesTest {

  private static final BecFields BEC = new BecFields("IDF", "dk", "1", "", "", "", "");

  private static SuSaveRequest su(String ind, String delay, String fgEarly, String fgLate, String nrEarly,
      String nrLate, String regime) {
    return new SuSaveRequest(null, 7L, 1L, null, null, 3L, "A", "10.0", "5", regime, ind, delay, fgEarly, fgLate,
        nrEarly, nrLate, BEC);
  }

  private static List<RuleViolation> run(Violations v) {
    try {
      v.throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations();
    }
  }

  private static List<String> keys(Violations v) {
    return run(v).stream().map(RuleViolation::key).toList();
  }

  @Test
  void saveSuWithValidValuesPasses() {
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "3", "5", "15", "", "", ""), "", "N", "", b -> true))).isEmpty();
  }

  @Test
  void lateFreegrowMayEqualEarlyButNotBeLess() {
    // GreaterThanLessThanValidator(..., equalAllowed=true, ...): "greater than or equal".
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "3", "5", "5", "", "", ""), "", "N", "", b -> true))).isEmpty();
    List<RuleViolation> v = run(Amd312FormRules.saveSu(su("Y", "3", "6", "5", "", "", ""), "", "N", "", b -> true));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.field.greaterthanOrEqual");
    assertThat(v.get(0).args()).containsExactly("Late (Freegrow)", "Early (Freegrow)");
  }

  @Test
  void noRegenOffsetsCarryTheLegacyFreegrowLabels() {
    List<RuleViolation> v = run(Amd312FormRules.saveSu(su("N", "", "", "", "1x", "5", ""), "", "N", "", b -> true));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.numeric.int.type");
    assertThat(v.get(0).args()).containsExactly("Early (Freegrow)");
  }

  @Test
  void regenOffsetFieldsRequiredOnlyWithoutANewRegime() {
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "", "5", "", "", "", ""), "", "N", "", b -> true)))
        .containsExactly("results.web.results505.Regen.required");
    assertThat(keys(Amd312FormRules.saveSu(su("N", "", "", "", "", "", ""), "", "N", "", b -> true)))
        .containsExactly("results.web.results505.noRegen.required");
    // A new regime (different from the loaded one) skips the rule: SAVE_SU copies the regime values.
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "", "", "", "", "", "123"), "99", "N", "", b -> true))).isEmpty();
    // The same regime as loaded still requires them.
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "", "", "", "", "", "123"), "123", "N", "", b -> true)))
        .containsExactly("results.web.results505.Regen.required");
  }

  @Test
  void clearingAPreviousRegimeIsRefusedWhileEditable() {
    List<RuleViolation> v = run(Amd312FormRules.saveSu(su("Y", "3", "5", "15", "", "", ""), "123", "N", "",
        b -> true));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.mandatory");
    assertThat(v.get(0).args()).containsExactly("Standards ID", "a previous value exists and Standards ID",
        "enabled for edit");
    // display-only (milestones declared) skips it
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "3", "5", "15", "", "", ""), "123", "Y", "", b -> true)))
        .isEmpty();
  }

  @Test
  void standardsIdWithADecimalPointIsRefused() {
    assertThat(keys(Amd312FormRules.saveSu(su("Y", "3", "5", "15", "", "", "12.0"), "", "N", "", b -> true)))
        .contains("results.web.error.invalid.value");
  }

  @Test
  void becRulesRunInLegacyOrderAndTheFunctionOnlyWithAZone() {
    SuSaveRequest r = new SuSaveRequest(null, 7L, 1L, null, null, 3L, "A", "10", "5", "", "Y", "3", "5", "15", "",
        "", new BecFields("", "dk", "", "", "", "", ""));
    assertThat(keys(Amd312FormRules.saveSu(r, "", "N", "", b -> {
      throw new AssertionError("RESULTS_VALIDATE_BGC must not run without a zone");
    }))).containsExactly("sil.error.usr.required", "results.error.usr.bgc.partial.entry");
    assertThat(run(Amd312FormRules.saveSu(su("Y", "3", "5", "15", "", "", ""), "", "N", "", b -> false)))
        .extracting(RuleViolation::key, RuleViolation::args)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("results.web.error.invalid.value",
            List.of("Bec/Bgc Combination")));
  }

  @Test
  void rationaleLengthIsCheckedOnSaveSuAgainstTheLoadedRationale() {
    assertThat(run(Amd312FormRules.saveSu(su("Y", "3", "5", "15", "", "", ""), "", "N", "x".repeat(2001),
        b -> true))).extracting(RuleViolation::args).containsExactly(List.of("Amendment Rational", "2000"));
  }

  @Test
  void forceFormatsBlanksTheInactiveObligationGroup() {
    SuSaveRequest y = Amd312FormRules.clearInactiveObligation(su("Y", "3", "5", "15", "1", "2", ""));
    assertThat(List.of(y.regenDelayOffsetYrs(), y.noRegenEarlyOffsetYrs(), y.noRegenLateOffsetYrs()))
        .containsExactly("3", "", "");
    SuSaveRequest blank = Amd312FormRules.clearInactiveObligation(su("", "3", "5", "15", "1", "2", ""));
    assertThat(List.of(blank.regenDelayOffsetYrs(), blank.freeGrowLateOffsetYrs(), blank.noRegenLateOffsetYrs()))
        .containsExactly("", "", "2");
  }

  private static LayerSaveRequest layer(String target, String horiz, String minPost, String maxPost, String ht,
      String unit) {
    return new LayerSaveRequest(null, 7L, "4", 9L, 1L, 3L, target, horiz, "", "", "", minPost, maxPost, "", ht, unit);
  }

  @Test
  void saveLayerValidators() {
    assertThat(keys(Amd312FormRules.saveLayer(layer("1200", "2.5", "100", "100", "50", "CM")))).isEmpty();
    assertThat(keys(Amd312FormRules.saveLayer(layer("100000", "", "", "", "", "")))).containsExactly(
        "sil.error.usr.field.range");
    assertThat(keys(Amd312FormRules.saveLayer(layer("", "0.05", "", "", "", "")))).containsExactly(
        "results.web.error.maxDecimalsExceeded", "sil.error.usr.field.range");
    assertThat(keys(Amd312FormRules.saveLayer(layer("", "", "200", "100", "", "")))).containsExactly(
        "sil.error.usr.field.greaterthanOrEqual");
    List<RuleViolation> combo = run(Amd312FormRules.saveLayer(layer("", "", "", "", "50", "")));
    assertThat(combo).extracting(RuleViolation::key).containsExactly("results.web.error.fieldcombo");
    assertThat(combo.get(0).args()).containsExactly("Height Relative to Comp, and Height Relative to Comp (Unit)");
    // 0-999 only checked when the unit is also entered
    assertThat(keys(Amd312FormRules.saveLayer(layer("", "", "", "", "1000", "CM"))))
        .containsExactly("sil.error.usr.field.range");
  }

  @Test
  void speciesValidatorsKeepEachListsOrder() {
    LocalDate approved = LocalDate.of(2001, 1, 1);
    assertThat(keys(Amd312FormRules.saveSpecies(true, "", "1.25", "4", approved)))
        .containsExactly("sil.error.usr.required", "results.web.error.maxDecimalsExceeded");
    assertThat(keys(Amd312FormRules.saveSpecies(false, "", "1.25", "4", approved)))
        .containsExactly("results.web.error.maxDecimalsExceeded", "sil.error.usr.required");
  }

  @Test
  void minHeightRequiredOnLayer4AndSingleFrom19940401() {
    assertThat(run(Amd312FormRules.saveSpecies(true, "FD", "", "I", null))).extracting(RuleViolation::args)
        .containsExactly(List.of("Preferred Min Height"));
    assertThat(keys(Amd312FormRules.saveSpecies(true, "FD", "", "3", null))).isEmpty();
    assertThat(keys(Amd312FormRules.saveSpecies(false, "FD", "", "4", LocalDate.of(1994, 3, 31)))).isEmpty();
    assertThat(keys(Amd312FormRules.saveSpecies(false, "FD", "", "4", LocalDate.of(1994, 4, 1))))
        .containsExactly("sil.error.usr.required");
  }

  @Test
  void copyLayersNeedsATargetAndMinHeightsForLayer4() {
    assertThat(keys(Amd312FormRules.copyLayers(List.of(), List.of(), null)))
        .containsExactly("results.web.error.usr.entry.empty.copy.list");
    assertThat(keys(Amd312FormRules.copyLayers(List.of("3", "4"), List.of("1.5", ""), null)))
        .containsExactly("results.web.usr.database.species.layer4MinHeightReq");
    assertThat(keys(Amd312FormRules.copyLayers(List.of("3"), List.of(""), null))).isEmpty();
    assertThat(keys(Amd312FormRules.copyLayers(List.of("4"), List.of(""), LocalDate.of(1990, 1, 1)))).isEmpty();
  }
}
