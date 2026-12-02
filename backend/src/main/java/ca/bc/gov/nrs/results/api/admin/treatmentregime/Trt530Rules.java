package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.function.UnaryOperator;

/**
 * RESULTS530 rules: {@code TreatmentRegimeListValidationManager} (TRLVM; docs/legacy/business-rules-java.md TL1-TL3
 * and B1-B4) and, after them, {@code RESULTS_TREATMENT_REGIME.validate} (V9.00899 body 445-514).
 */
final class Trt530Rules {

  static final String REQUIRED = "sil.error.usr.required";
  static final String BAD_BEC = "results.web.usr.database.record.badBEC";
  static final String BAD_BEC_SITE_SERIES = "results.web.usr.database.record.badBECSiteSeries";
  static final String CHILDREN_EXIST = "results.web.usr.database.record.treatmentRegimeChildrenExist";

  private Trt530Rules() {}

  /** TL1 (Go): {@code RequiredFieldValidator(queryForm, "orgUnitNum", "Org Unit")} (TRLVM:37,45). */
  static RuleViolation orgUnitRequired(Long orgUnitNo) {
    return orgUnitNo == null ? RuleViolation.fieldError("orgUnitNo", REQUIRED, "Org Unit") : null;
  }

  /**
   * Save (TRLVM:38-49): TL2 "Name is mandatory.", then {@code BecValidatorSet.initValidators(validator, "Save")}
   * (B1 Bgc Zone mandatory, B2 the alphanumeric chain, B3 left-to-right fill, B4 {@code RESULTS_VALIDATE_BGC} when a
   * zone is entered: "Invalid Bec/Bgc Combination."). Each validator reports independently (FormValidator).
   *
   * @param validBgc {@code RESULTS_VALIDATE_BGC} (null = 'N', else the canonical values)
   */
  static void formRules(Violations v, String name, BecFields b, UnaryOperator<BecFields> validBgc) {
    v.add(LegacyValidators.required("treatmentRegimeName", name, "Name"));
    v.add(LegacyValidators.required("bgcZoneCode", b.bgcZoneCode(), "Bgc Zone"));
    v.add(b.alphaNumericChain());
    v.add(b.fieldFill());
    if (!b.bgcZoneCode().isEmpty() && validBgc.apply(b) == null) {
      v.add(RuleViolation.fieldError("bgcZoneCode", "results.web.error.invalid.value", "Bec/Bgc Combination"));
    }
  }

  /**
   * {@code RESULTS_TREATMENT_REGIME.validate}: {@code validate_mandatories} (name, org unit, zone), then
   * {@code validate_bec} (a value entered and RESULTS_VALIDATE_BGC != 'Y': badBECSiteSeries when a site series,
   * site type or seral is entered, else badBEC). Returns the BEC values to store: RESULTS_VALIDATE_BGC's IN OUT
   * parameters overwrote the package globals with the canonical table values.
   */
  static BecFields packageRules(Violations v, String name, Long orgUnitNo, BecFields b,
      UnaryOperator<BecFields> validBgc) {
    if (name == null || name.isEmpty()) v.add(RuleViolation.error(REQUIRED, "Treatment Regime Name"));
    if (orgUnitNo == null) v.add(RuleViolation.error(REQUIRED, "Org Unit"));
    if (b.bgcZoneCode().isEmpty()) v.add(RuleViolation.error(REQUIRED, "BGC Zone"));
    if (!b.anyEntered()) return b;
    BecFields canonical = validBgc.apply(b);
    if (canonical != null) return canonical;
    boolean series = !b.becSiteSeriesCd().isEmpty() || !b.becSiteSeriesPhaseCd().isEmpty() || !b.becSeral().isEmpty();
    v.add(RuleViolation.error(series ? BAD_BEC_SITE_SERIES : BAD_BEC));
    return b;
  }

  /** {@code validate_remove} = {@code validate_ri}: no regime delete while activities exist (no cascade). */
  static RuleViolation noChildren(long activityCount) {
    return activityCount > 0 ? RuleViolation.error(CHILDREN_EXIST) : null;
  }
}
