package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuSaveRequest;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Predicate;

/**
 * The Java (Struts form) validators of RESULTS312, in the order
 * {@code Results312SsAmendRqstForm.initValidators} registered them (legacy
 * FormValidator ran each validator of the action and showed one error per
 * validator). The {@code sil.common.validators} the form imports are the
 * shared ports in {@code validation/LegacyValidators}; only the rule
 * orchestration is here.
 *
 * <p>Labels are the legacy ones verbatim, including the copy-paste
 * "Early (Freegrow)" / "Late (Freegrow)" on the No Regen fields (register M2).
 */
final class Amd312FormRules {

  /** RESULTS_CONSTANTS.C_ISIS_PROD_RLS_DATE: species min height is required from this approval date. */
  static final LocalDate SPECIES_HEIGHT_REQ_DATE = LocalDate.of(1994, 4, 1);

  private Amd312FormRules() {}

  /**
   * {@code Save_Su} validators (Results312SsAmendRqstForm.java initValidators, "Save_Su" block).
   *
   * @param r                 the request after {@link #clearInactiveObligation} (legacy forceFormats ran first)
   * @param oldRegimeId       the SU's regime as loaded (legacy p_old_standards_regime_id; null on add)
   * @param displayOnly       RESULTS_MILESTONES_DECLARED of the SU as loaded ("" on add: the new bean)
   * @param rationale         the SU's rationale as loaded (legacy saveBean.amendment_rationale_comment)
   * @param bgcValid          RESULTS_VALIDATE_BGC for the entered BEC (called only when a zone is entered)
   */
  static Violations saveSu(SuSaveRequest r, String oldRegimeId, String displayOnly, String rationale,
      Predicate<BecFields> bgcValid) {
    Violations v = new Violations();
    String newRegime = nz(r.standardsRegimeId());
    v.add(LegacyValidators.required("standardsUnitId", r.standardsUnitId(), "SU"));
    v.add(LegacyValidators.required("netArea", r.netArea(), "Net Area To be Reforested"));
    v.add(LegacyValidators.alphaNumeric("standardsUnitId", r.standardsUnitId(), "SU"));
    v.add(LegacyValidators.floatField("netArea", r.netArea(), "Net Area To be Reforested", false));
    v.add(LegacyValidators.decimalPlaces("netArea", r.netArea(), "Net Area To be Reforested",
        "results.web.error.maxDecimalsExceeded", 1));
    v.add(LegacyValidators.floatRange("netArea", r.netArea(), "Net Area To be Reforested", 0.0, 999999.9, false));
    v.add(LegacyValidators.floatField("standardsRegimeId", newRegime, "Standards ID", false));
    // validateRegimeID: a "." after the first character.
    if (!newRegime.isEmpty() && newRegime.indexOf('.') > 0) {
      v.add(RuleViolation.fieldError("standardsRegimeId", "results.web.error.invalid.value",
          "Standards ID, this field must be in an integer format"));
    }
    // nullChangedRegimeSave
    if ("N".equals(displayOnly) && !nz(oldRegimeId).isEmpty() && newRegime.isEmpty()) {
      v.add(RuleViolation.fieldError("standardsRegimeId", "sil.error.usr.mandatory", "Standards ID",
          "a previous value exists and Standards ID", "enabled for edit"));
    }
    v.add(LegacyValidators.floatField("maxAllowSoilDistPct", r.maxAllowSoilDistPct(), "Max Soil Disturbance", false));
    v.add(LegacyValidators.decimalPlaces("maxAllowSoilDistPct", r.maxAllowSoilDistPct(), "Max Soil Disturbance",
        "results.web.error.maxDecimalsExceeded", 1));
    v.add(LegacyValidators.floatRange("maxAllowSoilDistPct", r.maxAllowSoilDistPct(), "Max Soil Disturbance", 0.0,
        99.9, false));
    bec(v, r.bec() == null ? new BecFields(null, null, null, null, null, null, null) : r.bec(), bgcValid);
    v.add(LegacyValidators.integer("regenDelayOffsetYrs", r.regenDelayOffsetYrs(), "Regen", false, true));
    v.add(LegacyValidators.floatRange("regenDelayOffsetYrs", r.regenDelayOffsetYrs(), "Regen", 0, 99, false));
    v.add(regenOffsetFieldsRequired(r, oldRegimeId));
    v.add(LegacyValidators.integer("noRegenEarlyOffsetYrs", r.noRegenEarlyOffsetYrs(), "Early (Freegrow)", false,
        true));
    v.add(LegacyValidators.floatRange("noRegenEarlyOffsetYrs", r.noRegenEarlyOffsetYrs(), "Early (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.integer("freeGrowEarlyOffsetYrs", r.freeGrowEarlyOffsetYrs(), "Early (Freegrow)", false,
        true));
    v.add(LegacyValidators.floatRange("freeGrowEarlyOffsetYrs", r.freeGrowEarlyOffsetYrs(), "Early (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.integer("noRegenLateOffsetYrs", r.noRegenLateOffsetYrs(), "Late (Freegrow)", false, true));
    v.add(LegacyValidators.floatRange("noRegenLateOffsetYrs", r.noRegenLateOffsetYrs(), "Late (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.greaterOrEqual("noRegenLateOffsetYrs", r.noRegenEarlyOffsetYrs(), r.noRegenLateOffsetYrs(),
        "Late (Freegrow)", "Early (Freegrow)"));
    v.add(LegacyValidators.integer("freeGrowLateOffsetYrs", r.freeGrowLateOffsetYrs(), "Late (Freegrow)", false,
        true));
    v.add(LegacyValidators.floatRange("freeGrowLateOffsetYrs", r.freeGrowLateOffsetYrs(), "Late (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.greaterOrEqual("freeGrowLateOffsetYrs", r.freeGrowEarlyOffsetYrs(), r.freeGrowLateOffsetYrs(),
        "Late (Freegrow)", "Early (Freegrow)"));
    // amendmentRationalMaxLength checks the rationale held in the form, i.e. as loaded.
    if (!nz(rationale).isEmpty() && rationale.length() > 2000) {
      v.add(RuleViolation.error("results.web.error.invalid.length", "Amendment Rational", "2000"));
    }
    return v;
  }

  /**
   * {@code regenOffsetFieldsRequired} (PT 44375): only when no new regime is
   * entered or it equals the loaded one. Obligation 'N' needs the No Regen
   * late offset; 'Y' needs the regen delay and the FG late offset.
   */
  static RuleViolation regenOffsetFieldsRequired(SuSaveRequest r, String loadedRegimeId) {
    String newRegime = nz(r.standardsRegimeId());
    String loaded = nz(loadedRegimeId);
    if (!newRegime.isEmpty() && (loaded.isEmpty() || !newRegime.equals(loaded))) return null;
    String ind = nz(r.regenObligationInd());
    if ("N".equals(ind)) {
      if (blank(r.noRegenLateOffsetYrs())) return RuleViolation.error("results.web.results505.noRegen.required");
    } else if ("Y".equals(ind)
        && (blank(r.regenDelayOffsetYrs()) || blank(r.freeGrowLateOffsetYrs()))) {
      return RuleViolation.error("results.web.results505.Regen.required");
    }
    return null;
  }

  /**
   * Legacy forceFormats (every action): obligation 'Y' blanks the No Regen
   * offsets; anything else (including blank) blanks the regen delay and the
   * FG offsets. The page's clearRegenObligations did the same on the client.
   */
  static SuSaveRequest clearInactiveObligation(SuSaveRequest r) {
    boolean regen = "Y".equals(r.regenObligationInd());
    return new SuSaveRequest(r.keyCheck(), r.stockingStandardUnitId(), r.revisionCountSsua(), r.stockingEcologyId(),
        r.revisionCountSe(), r.openingRevisionCount(), r.standardsUnitId(), r.netArea(), r.maxAllowSoilDistPct(),
        r.standardsRegimeId(), r.regenObligationInd(),
        regen ? r.regenDelayOffsetYrs() : "", regen ? r.freeGrowEarlyOffsetYrs() : "",
        regen ? r.freeGrowLateOffsetYrs() : "", regen ? "" : r.noRegenEarlyOffsetYrs(),
        regen ? "" : r.noRegenLateOffsetYrs(), r.bec());
  }

  /**
   * BecValidatorSet.initValidators(form, "Save_Su"): Bgc Zone mandatory, the
   * alpha-numeric chain (first failure only), bgcFieldFill, then bgcValid
   * (RESULTS_VALIDATE_BGC, only when a zone is entered: "Invalid Bec/Bgc Combination.").
   */
  static void bec(Violations v, BecFields b, Predicate<BecFields> bgcValid) {
    v.add(LegacyValidators.required("bgcZoneCode", b.bgcZoneCode(), "Bgc Zone"));
    // BecFields values are trimmed and non-null, so its chain / fill checks are this form's.
    v.add(b.alphaNumericChain());
    v.add(b.fieldFill());
    if (!b.bgcZoneCode().isEmpty() && !bgcValid.test(b)) {
      v.add(RuleViolation.fieldError("bgcZoneCode", "results.web.error.invalid.value", "Bec/Bgc Combination"));
    }
  }

  /** {@code Save Layer} validators, in registration order. */
  static Violations saveLayer(LayerSaveRequest r) {
    Violations v = new Violations();
    v.add(LegacyValidators.integer("targetStocking", r.targetStocking(), "Well Spaced Trees (Target)", false, true));
    v.add(LegacyValidators.floatField("minHorizontalDistance", r.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", false));
    v.add(LegacyValidators.decimalPlaces("minHorizontalDistance", r.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", "results.web.error.maxDecimalsExceeded", 1));
    v.add(LegacyValidators.floatRange("minHorizontalDistance", r.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", 0.1, 99.9, false));
    v.add(LegacyValidators.integer("minPrefStockingStandard", r.minPrefStockingStandard(),
        "Well Spaced Trees (Min Pref)", false, true));
    v.add(LegacyValidators.integer("minStockingStandard", r.minStockingStandard(), "Well Spaced Trees (Min)", false,
        true));
    v.add(LegacyValidators.integer("residualBasalArea", r.residualBasalArea(), "Residual Basal Area", false, true));
    v.add(LegacyValidators.integer("minPostSpacing", r.minPostSpacing(), "Post Spacing Density (Min)", false, true));
    v.add(LegacyValidators.integer("maxPostSpacing", r.maxPostSpacing(), "Post Spacing Density (Max)", false, true));
    v.add(LegacyValidators.greaterOrEqual("maxPostSpacing", r.minPostSpacing(), r.maxPostSpacing(), "Post Density (Max)",
        "Post Density (Min)"));
    v.add(LegacyValidators.integer("maxConifer", r.maxConifer(), "Max Coniferous", false, true));
    v.add(LegacyValidators.andFields("hghtRelativeToComp", List.of(nz(r.hghtRelativeToComp()), nz(r.treeSizeUnitCode())),
        List.of("Height Relative to Comp", "Height Relative to Comp (Unit)"), "results.web.error.fieldcombo"));
    v.add(LegacyValidators.integer("hghtRelativeToComp", r.hghtRelativeToComp(), "Height Relative to Comp", false,
        true));
    if (!blank(r.hghtRelativeToComp()) && !blank(r.treeSizeUnitCode())) {
      v.add(LegacyValidators.integerLimits("hghtRelativeToComp", r.hghtRelativeToComp(), "Height Relative to Comp", 0, 999));
    }
    v.add(LegacyValidators.integerLimits("targetStocking", r.targetStocking(), "Well Spaced Trees (Target)", 0, 99999));
    v.add(LegacyValidators.integerLimits("minPrefStockingStandard", r.minPrefStockingStandard(), "Well Spaced Trees (Min Pref)", 0,
        99999));
    v.add(LegacyValidators.integerLimits("minStockingStandard", r.minStockingStandard(), "Well Spaced Trees (Min)", 0, 99999));
    v.add(LegacyValidators.integerLimits("residualBasalArea", r.residualBasalArea(), "Residual Basal Area", 0, 99999));
    v.add(LegacyValidators.integerLimits("minPostSpacing", r.minPostSpacing(), "Post Spacing Density (Min)", 0, 99999));
    v.add(LegacyValidators.integerLimits("maxPostSpacing", r.maxPostSpacing(), "Post Spacing Density (Max)", 0, 99999));
    v.add(LegacyValidators.integerLimits("maxConifer", r.maxConifer(), "Max Coniferous", 0, 99999));
    return v;
  }

  /**
   * {@code Save Preferred} / {@code Save Acceptable}. The two lists registered
   * the same validators in a different order.
   *
   * @param approveDate the opening's approval date (null when none)
   */
  static Violations saveSpecies(boolean preferred, String code, String minHeight, String layerCode,
      LocalDate approveDate) {
    String list = preferred ? "Preferred" : "Acceptable";
    String hl = list + " Min Height";
    Violations v = new Violations();
    RuleViolation mandatory = LegacyValidators.required("silvTreeSpeciesCodeNew", code, list + " Species");
    RuleViolation decimals = LegacyValidators.decimalPlaces("minHeight", minHeight, hl,
        "results.web.error.maxDecimalsExceeded", 1);
    RuleViolation required = minHeightRequired(minHeight, layerCode, approveDate, hl);
    RuleViolation number = LegacyValidators.floatField("minHeight", minHeight, hl, false);
    RuleViolation range = LegacyValidators.floatRange("minHeight", minHeight, hl, 0.0, 99.9, false);
    if (preferred) {
      v.add(mandatory).add(decimals).add(required).add(number).add(range);
    } else {
      v.add(decimals).add(mandatory).add(required).add(number).add(range);
    }
    return v;
  }

  /** preferred/acceptableMinHeightRequired: layer 4 or I, blank height, approved on/after 1994-04-01 or not approved. */
  static RuleViolation minHeightRequired(String minHeight, String layerCode, LocalDate approveDate, String label) {
    String layer = nz(layerCode);
    if (!layer.isEmpty() && blank(minHeight) && heightRequiredByDate(approveDate)
        && ("4".equals(layer) || "I".equals(layer))) {
      return RuleViolation.fieldError("minHeight", "sil.error.usr.required", label);
    }
    return null;
  }

  /** openingApprovalDateGreaterThenSpeciesReqDate: true when not approved, or approved on/after 1994-04-01. */
  static boolean heightRequiredByDate(LocalDate approveDate) {
    return approveDate == null || !approveDate.isBefore(SPECIES_HEIGHT_REQ_DATE);
  }

  /**
   * {@code Copy Layers}: allowCopyValidator, then copyLayerMinHeightReq (copying
   * to layer 4 needs a min height on every species of the shown layer).
   */
  static Violations copyLayers(List<String> targets, List<String> focusMinHeights, LocalDate approveDate) {
    Violations v = new Violations();
    if (targets == null || targets.isEmpty()) {
      v.add(RuleViolation.error("results.web.error.usr.entry.empty.copy.list"));
    }
    if (targets != null && heightRequiredByDate(approveDate) && targets.contains("4")
        && focusMinHeights.stream().anyMatch(Amd312FormRules::blank)) {
      v.add(RuleViolation.error("results.web.usr.database.species.layer4MinHeightReq"));
    }
    return v;
  }

  static boolean blank(String s) {
    return s == null || s.trim().isEmpty();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }
}
