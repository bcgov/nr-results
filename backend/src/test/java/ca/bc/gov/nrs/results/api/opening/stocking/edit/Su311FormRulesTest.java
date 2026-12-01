package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311FormRules.LayerForm;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311FormRules.SuForm;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Results311AppVarForm validators (:638-763), forceFormats (:1116-1154) and clearStaleRegenValues (:1097-1111). */
class Su311FormRulesTest {

  private static final BecFields BEC = new BecFields("CWH", "vm", "1", "", "01", "", "");
  private static final BecFields NO_BEC = new BecFields("", "", "", "", "", "", "");

  private static SuForm form(String su, String net, String soil, String regime, BecFields bec, String ind,
      String delay, String fgE, String fgL, String nrE, String nrL) {
    return new SuForm(su, net, soil, regime, bec, ind, delay, fgE, fgL, nrE, nrL);
  }

  private static SuForm ok() {
    return form("A1", "12.5", "5", "", BEC, "Y", "3", "5", "10", "", "");
  }

  private static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  private static List<String> args(List<RuleViolation> v, int i) {
    return v.get(i).args();
  }

  private static List<RuleViolation> save(SuForm f) {
    return Su311FormRules.saveSu(f, Su311Mode.COR, "N", "", false, false, b -> true);
  }

  // ── forceFormats / clearStaleRegenValues ──────────────────────────────

  @Test
  void forceFormatsDefaultsSoilOnANewSuUpperCasesSuAndZoneLowerCasesSubzone() {
    SuForm f = Su311FormRules.forceFormats(form("a1", "1", "", "", new BecFields("cwh", "VM", "", "", "", "", ""),
        "Y", "3", "", "10", "1", "2"), true);
    assertThat(f.maxAllowSoilDistPct()).isEqualTo("5");
    assertThat(f.standardsUnitId()).isEqualTo("A1");
    assertThat(f.bec().bgcZoneCode()).isEqualTo("CWH");
    assertThat(f.bec().bgcSubzoneCode()).isEqualTo("vm");
  }

  @Test
  void forceFormatsLeavesABlankSoilBlankOnAnExistingSu() {
    assertThat(Su311FormRules.forceFormats(form("A", "1", "", "", NO_BEC, "Y", "", "", "", "", ""), false)
        .maxAllowSoilDistPct()).isEmpty();
  }

  @Test
  void clearStaleRegenValuesBlanksTheInactiveGroup() {
    SuForm y = Su311FormRules.forceFormats(form("A", "1", "5", "", NO_BEC, "Y", "3", "4", "9", "1", "2"), false);
    assertThat(List.of(y.regenDelayOffsetYrs(), y.freeGrowEarlyOffsetYrs(), y.freeGrowLateOffsetYrs()))
        .containsExactly("3", "4", "9");
    assertThat(List.of(y.noRegenEarlyOffsetYrs(), y.noRegenLateOffsetYrs())).containsExactly("", "");
    SuForm n = Su311FormRules.forceFormats(form("A", "1", "5", "", NO_BEC, "N", "3", "4", "9", "1", "2"), false);
    assertThat(List.of(n.regenDelayOffsetYrs(), n.freeGrowEarlyOffsetYrs(), n.freeGrowLateOffsetYrs()))
        .containsExactly("", "", "");
    assertThat(List.of(n.noRegenEarlyOffsetYrs(), n.noRegenLateOffsetYrs())).containsExactly("1", "2");
  }

  @Test
  void anIndicatorOtherThanNClearsNoRegenValues() {
    SuForm f = Su311FormRules.forceFormats(form("A", "1", "5", "", NO_BEC, "", "3", "", "", "1", "2"), false);
    assertThat(f.noRegenLateOffsetYrs()).isEmpty();
    assertThat(f.regenDelayOffsetYrs()).isEqualTo("3");
  }

  // ── Save_Su ───────────────────────────────────────────────────────────

  @Test
  void aValidFormPasses() {
    assertThat(save(ok())).isEmpty();
  }

  @Test
  void suAndNetAreaAreMandatoryInLegacyOrder() {
    List<RuleViolation> v = save(form("", "", "5", "", BEC, "Y", "3", "", "10", "", ""));
    assertThat(keys(v)).startsWith("sil.error.usr.required", "sil.error.usr.required");
    assertThat(args(v, 0)).containsExactly("SU");
    assertThat(args(v, 1)).containsExactly("Net Area To be Reforested");
  }

  @Test
  void suMustBeAlphanumeric() {
    List<RuleViolation> v = save(form("A-1", "1", "5", "", BEC, "Y", "3", "", "10", "", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.field.notAlphaNumeric");
  }

  @Test
  void netAreaNumericDecimalsAndRange() {
    assertThat(keys(save(form("A", "x", "5", "", BEC, "Y", "3", "", "10", "", ""))))
        .containsExactly("sil.error.usr.numeric.float.type");
    List<RuleViolation> v = save(form("A", "1.25", "5", "", BEC, "Y", "3", "", "10", "", ""));
    assertThat(keys(v)).containsExactly("results.web.error.maxDecimalsExceeded");
    assertThat(args(v, 0)).containsExactly("Net Area To be Reforested", "1");
    List<RuleViolation> r = save(form("A", "1000000", "5", "", BEC, "Y", "3", "", "10", "", ""));
    assertThat(keys(r)).containsExactly("sil.error.usr.field.range");
    assertThat(args(r, 0)).containsExactly("Net Area To be Reforested", "0.0", "999999.9");
    assertThat(keys(save(form("A", "-1", "5", "", BEC, "Y", "3", "", "10", "", ""))))
        .containsExactly("sil.error.usr.float.negative");
  }

  @Test
  void standardsIdMustBeNumericWithoutADecimalPoint() {
    assertThat(keys(save(form("A", "1", "5", "x", BEC, "Y", "3", "", "10", "", ""))))
        .containsExactly("sil.error.usr.numeric.float.type");
    List<RuleViolation> v = save(form("A", "1", "5", "12.0", BEC, "Y", "3", "", "10", "", ""));
    assertThat(keys(v)).containsExactly("results.web.error.invalid.value");
    assertThat(args(v, 0)).containsExactly("Standards ID, this field must be in an integer format");
  }

  @Test
  void nullChangedRegimeSaveOnlyWhenTheRegimeIsEditable() {
    SuForm blankRegime = form("A", "1", "5", "", BEC, "Y", "3", "", "10", "", "");
    List<RuleViolation> v = Su311FormRules.saveSu(blankRegime, Su311Mode.SPA, "N", "77", false, false, b -> true);
    assertThat(keys(v)).containsExactly("sil.error.usr.mandatory");
    assertThat(args(v, 0)).containsExactly("Standards ID", "a previous value exists and Standards ID",
        "enabled for edit");
    // Milestones declared: the regime is display-only.
    assertThat(Su311FormRules.saveSu(blankRegime, Su311Mode.SPA, "Y", "77", false, false, b -> true)).isEmpty();
  }

  @Test
  void spaNeedsARegimeWhenAnotherSuHasOne() {
    SuForm blankRegime = form("A", "1", "5", "", BEC, "Y", "3", "", "10", "", "");
    assertThat(keys(Su311FormRules.saveSu(blankRegime, Su311Mode.SPA, "", "", true, true, b -> true)))
        .containsExactly("resutls.web.usr.database.record.SUMandatoryRegime");
    assertThat(Su311FormRules.saveSu(blankRegime, Su311Mode.COR, "", "", true, true, b -> true)).isEmpty();
  }

  @Test
  void maxSoilDisturbanceNumericDecimalsAndRange() {
    assertThat(keys(save(form("A", "1", "5.55", "", BEC, "Y", "3", "", "10", "", ""))))
        .containsExactly("results.web.error.maxDecimalsExceeded");
    List<RuleViolation> v = save(form("A", "1", "100", "", BEC, "Y", "3", "", "10", "", ""));
    assertThat(args(v, 0)).containsExactly("Max Soil Disturbance", "0.0", "99.9");
  }

  @Test
  void becValidatorSetRequiresAZoneThenAlphaThenFillThenTheDbCheck() {
    List<RuleViolation> v = save(form("A", "1", "5", "", NO_BEC, "Y", "3", "", "10", "", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.required");
    assertThat(args(v, 0)).containsExactly("Bgc Zone");

    List<RuleViolation> alpha = save(form("A", "1", "5", "", new BecFields("C#", "v!", "", "", "", "", ""), "Y",
        "3", "", "10", "", ""));
    assertThat(keys(alpha)).containsExactly("sil.error.usr.field.notAlphaNumeric");
    assertThat(args(alpha, 0)).containsExactly("BGC Zone");

    List<RuleViolation> fill = save(form("A", "1", "5", "", new BecFields("", "vm", "", "", "", "", ""), "Y", "3",
        "", "10", "", ""));
    assertThat(keys(fill)).containsExactly("sil.error.usr.required", "results.error.usr.bgc.partial.entry");

    List<RuleViolation> invalid = Su311FormRules.saveSu(ok(), Su311Mode.COR, "N", "", false, false, b -> false);
    assertThat(keys(invalid)).containsExactly("results.web.error.invalid.value");
    assertThat(args(invalid, 0)).containsExactly("Bec/Bgc Combination");
  }

  @Test
  void offsetsAreIntegersInRangeWithFreegrowLabels() {
    List<RuleViolation> v = save(form("A", "1", "5", "", BEC, "Y", "x", "", "10", "", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.numeric.int.type");
    assertThat(args(v, 0)).containsExactly("Regen");
    List<RuleViolation> r = save(form("A", "1", "5", "", BEC, "Y", "100", "", "10", "", ""));
    assertThat(keys(r)).containsExactly("sil.error.usr.field.range");
    assertThat(args(r, 0)).containsExactly("Regen", "0.0", "99.0");
    List<RuleViolation> nr = save(form("A", "1", "5", "", BEC, "N", "", "", "", "x", "4"));
    assertThat(args(nr, 0)).containsExactly("Early (Freegrow)");
  }

  @Test
  void lateMustBeGreaterThanOrEqualToEarly() {
    List<RuleViolation> v = save(form("A", "1", "5", "", BEC, "Y", "3", "10", "5", "", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.field.greaterthanOrEqual");
    assertThat(args(v, 0)).containsExactly("Late (Freegrow)", "Early (Freegrow)");
    assertThat(save(form("A", "1", "5", "", BEC, "Y", "3", "5", "5", "", ""))).isEmpty();
    assertThat(keys(save(form("A", "1", "5", "", BEC, "N", "", "", "", "6", "2"))))
        .containsExactly("sil.error.usr.field.greaterthanOrEqual");
  }

  @Test
  void regenOffsetFieldsRequiredUnlessAddingWithARegime() {
    assertThat(keys(save(form("A", "1", "5", "", BEC, "Y", "", "", "10", "", ""))))
        .containsExactly("results.web.results505.Regen.required");
    assertThat(keys(save(form("A", "1", "5", "", BEC, "Y", "3", "", "", "", ""))))
        .containsExactly("results.web.results505.Regen.required");
    assertThat(keys(save(form("A", "1", "5", "", BEC, "N", "", "", "", "1", ""))))
        .containsExactly("results.web.results505.noRegen.required");
    SuForm addWithRegime = form("A", "1", "5", "88", BEC, "Y", "", "", "", "", "");
    assertThat(Su311FormRules.saveSu(addWithRegime, Su311Mode.SPA, "", "", false, true, b -> true)).isEmpty();
    // Existing SU (not from Add): checked even with a regime.
    assertThat(keys(Su311FormRules.saveSu(addWithRegime, Su311Mode.SPA, "N", "88", false, false, b -> true)))
        .containsExactly("results.web.results505.Regen.required");
  }

  // ── Save Layer ────────────────────────────────────────────────────────

  private static LayerForm layer(String target, String horiz, String minPref, String min, String basal,
      String postMin, String postMax, String conif, String ht, String unit) {
    return new LayerForm(target, horiz, minPref, min, basal, postMin, postMax, conif, ht, unit);
  }

  @Test
  void layerValidatorsInLegacyOrder() {
    assertThat(Su311FormRules.saveLayer(layer("1200", "2.5", "700", "600", "", "100", "200", "", "", ""))).isEmpty();
    List<RuleViolation> v = Su311FormRules.saveLayer(layer("x", "0", "", "", "", "", "", "", "", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.numeric.int.type", "sil.error.usr.field.range");
    assertThat(args(v, 1)).containsExactly("Well Spaced Trees (Min Horiz)", "0.1", "99.9");
    List<RuleViolation> r = Su311FormRules.saveLayer(layer("100000", "", "", "", "", "", "", "", "", ""));
    assertThat(keys(r)).containsExactly("sil.error.usr.field.range");
    assertThat(args(r, 0)).containsExactly("Well Spaced Trees (Target)", "0", "99999");
  }

  @Test
  void postDensityMaxMustBeAtLeastMin() {
    List<RuleViolation> v = Su311FormRules.saveLayer(layer("", "", "", "", "", "300", "200", "", "", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.field.greaterthanOrEqual");
    assertThat(args(v, 0)).containsExactly("Post Density (Max)", "Post Density (Min)");
  }

  @Test
  void heightRelativeToCompNeedsItsUnitAndItsRangeOnlyWithTheUnit() {
    List<RuleViolation> v = Su311FormRules.saveLayer(layer("", "", "", "", "", "", "", "", "1500", ""));
    assertThat(keys(v)).containsExactly("results.web.error.fieldcombo");
    assertThat(args(v, 0)).containsExactly("Height Relative to Comp, and Height Relative to Comp (Unit)");
    List<RuleViolation> r = Su311FormRules.saveLayer(layer("", "", "", "", "", "", "", "", "1500", "CM"));
    assertThat(keys(r)).containsExactly("sil.error.usr.field.range");
    assertThat(args(r, 0)).containsExactly("Height Relative to Comp", "0", "999");
  }

  // ── Delete Layer / Copy Layers / species / comment ────────────────────

  @Test
  void deleteLayerNeedsNoSpecies() {
    assertThat(keys(Su311FormRules.deleteLayer(1, 2))).containsExactly(
        "results.web.error.usr.no.pref.species.allowed.for.delete",
        "results.web.error.usr.no.acc.species.allowed.for.delete");
    assertThat(Su311FormRules.deleteLayer(0, 0)).isEmpty();
  }

  @Test
  void copyNeedsATargetAndLayer4NeedsMinHeights() {
    assertThat(keys(Su311FormRules.copyLayers(List.of(), "2000-01-01", true)))
        .containsExactly("results.web.error.usr.entry.empty.copy.list");
    assertThat(keys(Su311FormRules.copyLayers(List.of("3", "4"), "2000-01-01", true)))
        .containsExactly("results.web.usr.database.species.layer4MinHeightReq");
    assertThat(Su311FormRules.copyLayers(List.of("3"), "2000-01-01", true)).isEmpty();
    // Approved before 1994-04-01: no min height rule.
    assertThat(Su311FormRules.copyLayers(List.of("4"), "1990-05-01", true)).isEmpty();
    // No approve date: the rule applies.
    assertThat(Su311FormRules.copyLayers(List.of("4"), "", true)).isNotEmpty();
  }

  @Test
  void speciesRulesInEachListsOrder() {
    List<RuleViolation> p = Su311FormRules.saveSpecies(true, "4", "", "1.25", "2001-01-01");
    assertThat(keys(p)).containsExactly("sil.error.usr.required", "results.web.error.maxDecimalsExceeded");
    assertThat(args(p, 0)).containsExactly("Preferred Species");
    List<RuleViolation> a = Su311FormRules.saveSpecies(false, "4", "", "1.25", "2001-01-01");
    assertThat(keys(a)).containsExactly("results.web.error.maxDecimalsExceeded", "sil.error.usr.required");
    assertThat(args(a, 1)).containsExactly("Acceptable Species");
  }

  @Test
  void minHeightIsMandatoryOnLayer4AndSingleForOpeningsApprovedFrom1994() {
    List<RuleViolation> v = Su311FormRules.saveSpecies(true, "I", "FD", "", "1994-04-01");
    assertThat(keys(v)).containsExactly("sil.error.usr.required");
    assertThat(args(v, 0)).containsExactly("Preferred Min Height");
    assertThat(Su311FormRules.saveSpecies(true, "3", "FD", "", "2001-01-01")).isEmpty();
    assertThat(Su311FormRules.saveSpecies(true, "4", "FD", "", "1994-03-31")).isEmpty();
    assertThat(keys(Su311FormRules.saveSpecies(false, "4", "FD", "100", "")))
        .containsExactly("sil.error.usr.field.range");
  }

  @Test
  void rationaleIsLimitedTo1950CharactersWithTheModeTitle() {
    List<RuleViolation> v = Su311FormRules.saveComment(Su311Mode.VAR, "x".repeat(1951));
    assertThat(keys(v)).containsExactly("results.web.error.invalid.length");
    assertThat(args(v, 0)).containsExactly("Approved Variation Rationale", "1950");
    assertThat(Su311FormRules.saveComment(Su311Mode.VAR, "x".repeat(1950))).isEmpty();
  }
}
