package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * The RESULTS311 Java form validators ({@code Results311AppVarForm.initValidators}, :638-763), one method per
 * legacy validator, run in the legacy registration order; every failing validator adds its message
 * (FormValidator), a validator chain stops at its first failure. Also {@code forceFormats} (:1116-1154) and
 * {@code clearStaleRegenValues} (:1097-1111).
 */
public final class Su311FormRules {

  /** {@code RESULTS_CONSTANTS.C_ISIS_PROD_RLS_DATE}: min heights are required for openings approved from then on. */
  static final LocalDate SPECIES_HEIGHT_REQUIRED_FROM = LocalDate.of(1994, 4, 1);

  /** Rationale comment limit ({@code rationaleCommentLength}, :493-506; register R12). */
  static final int RATIONALE_MAX = 1950;

  static final String DECIMALS = "results.web.error.maxDecimalsExceeded";

  private Su311FormRules() {}

  /** The SU form after {@code forceFormats}, with disabled fields already holding their stored values. */
  public record SuForm(
      String standardsUnitId,
      String netArea,
      String maxAllowSoilDistPct,
      String newStandardsRegimeId,
      BecFields bec,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs) {}

  /** A layer's ten values, as typed. */
  public record LayerForm(
      String targetStocking,
      String minHorizontalDistance,
      String minPrefStockingStandard,
      String minStockingStandard,
      String residualBasalArea,
      String minPostSpacing,
      String maxPostSpacing,
      String maxConifer,
      String hghtRelativeToComp,
      String treeSizeUnitCode) {}

  // ── forceFormats ─────────────────────────────────────────────────────

  /**
   * {@code forceFormats} for Save_Su: a blank Max Soil Disturbance on a new SU becomes "5"; SU upper-cased; BGC
   * zone upper-cased and subzone lower-cased; then {@code clearStaleRegenValues}: unless the indicator is "N" the
   * No Regen values are cleared, else Regen Delay and Free Growing Early / Late are (JS {@code clearRegenObligations}).
   */
  public static SuForm forceFormats(SuForm f, boolean adding) {
    String soil = f.maxAllowSoilDistPct();
    if (blank(soil) && adding) soil = "5";
    String su = blank(f.standardsUnitId()) ? f.standardsUnitId() : f.standardsUnitId().toUpperCase(Locale.ROOT);
    BecFields b = f.bec();
    BecFields bec = new BecFields(b.bgcZoneCode().toUpperCase(Locale.ROOT), b.bgcSubzoneCode().toLowerCase(Locale.ROOT),
        b.bgcVariant(), b.bgcPhase(), b.becSiteSeriesCd(), b.becSiteSeriesPhaseCd(), b.becSeral());
    String ind = nz(f.regenObligationInd());
    boolean noRegen = "N".equals(ind);
    return new SuForm(su, f.netArea(), soil, f.newStandardsRegimeId(), bec, f.regenObligationInd(),
        noRegen ? "" : f.regenDelayOffsetYrs(),
        noRegen ? "" : f.freeGrowEarlyOffsetYrs(),
        noRegen ? "" : f.freeGrowLateOffsetYrs(),
        noRegen ? f.noRegenEarlyOffsetYrs() : "",
        noRegen ? f.noRegenLateOffsetYrs() : "");
  }

  // ── Save_Su ──────────────────────────────────────────────────────────

  /**
   * The Save_Su validators in registration order (:672-713).
   *
   * @param displayOnly     the SU's {@code stds_regime_id_display_only} (RESULTS_MILESTONES_DECLARED); "" for a new SU
   * @param oldRegimeId     the SU's stored regime ({@code p_old_standards_regime_id}); "" for a new SU
   * @param anySuHasRegime  some SU listed for the opening has a regime (the {@code RegimeIDRequired} loop)
   * @param fromAdd         the SU is being added ({@code isFromAdd()})
   * @param validBgc        {@code RESULTS_VALIDATE_BGC} = 'Y' ({@code BecValidatorSet.bgcValid})
   */
  public static List<RuleViolation> saveSu(SuForm f, Su311Mode mode, String displayOnly, String oldRegimeId,
      boolean anySuHasRegime, boolean fromAdd, Predicate<BecFields> validBgc) {
    Out v = new Out();
    v.add(LegacyValidators.required("standardsUnitId", f.standardsUnitId(), "SU"));
    v.add(LegacyValidators.required("netArea", f.netArea(), "Net Area To be Reforested"));
    v.add(LegacyValidators.alphaNumeric("standardsUnitId", f.standardsUnitId(), "SU"));
    v.add(LegacyValidators.floatField("netArea", f.netArea(), "Net Area To be Reforested", false));
    v.add(LegacyValidators.decimalPlaces("netArea", f.netArea(), "Net Area To be Reforested", DECIMALS, 1));
    v.add(LegacyValidators.floatRange("netArea", f.netArea(), "Net Area To be Reforested", 0.0, 999999.9, false));
    v.add(LegacyValidators.floatField("newStandardsRegimeId", f.newStandardsRegimeId(), "Standards ID", false));
    v.add(validateRegimeId(f.newStandardsRegimeId()));
    v.add(nullChangedRegimeSave(displayOnly, oldRegimeId, f.newStandardsRegimeId()));
    v.add(regimeIdRequired(mode, f.newStandardsRegimeId(), anySuHasRegime));
    v.add(LegacyValidators.floatField("maxAllowSoilDistPct", f.maxAllowSoilDistPct(), "Max Soil Disturbance", false));
    v.add(LegacyValidators.decimalPlaces("maxAllowSoilDistPct", f.maxAllowSoilDistPct(), "Max Soil Disturbance",
        DECIMALS, 1));
    v.add(LegacyValidators.floatRange("maxAllowSoilDistPct", f.maxAllowSoilDistPct(), "Max Soil Disturbance", 0.0,
        99.9, false));
    becValidatorSet(v, f.bec(), validBgc);
    offsets(v, f, fromAdd);
    return violations(v);
  }

  /** {@code validateRegimeID} (:281-302): a "." after the first character. */
  static RuleViolation validateRegimeId(String id) {
    if (!blank(id) && id.indexOf('.') > 0) {
      return RuleViolation.fieldError("newStandardsRegimeId", "results.web.error.invalid.value",
          "Standards ID, this field must be in an integer format");
    }
    return null;
  }

  /** {@code nullChangedRegimeSave} (:329-344): an editable regime that had a value may not be blanked. */
  static RuleViolation nullChangedRegimeSave(String displayOnly, String oldRegimeId, String newRegimeId) {
    if ("N".equals(displayOnly) && !blank(oldRegimeId) && blank(newRegimeId)) {
      return RuleViolation.fieldError("newStandardsRegimeId", "sil.error.usr.mandatory", "Standards ID",
          "a previous value exists and Standards ID", "enabled for edit");
    }
    return null;
  }

  /** {@code RegimeIDRequired} (:306-327): in SPA, a blank regime when any SU of the opening has one. */
  static RuleViolation regimeIdRequired(Su311Mode mode, String newRegimeId, boolean anySuHasRegime) {
    if (mode == Su311Mode.SPA && blank(newRegimeId) && anySuHasRegime) {
      return RuleViolation.fieldError("newStandardsRegimeId", "resutls.web.usr.database.record.SUMandatoryRegime");
    }
    return null;
  }

  /**
   * {@code BecValidatorSet.initValidators(validator, "Save_Su")} (non-Search branch): BGC Zone mandatory, the
   * alphanumeric chain (first failure), left-to-right fill, then the DB combination check when a zone is given.
   */
  static void becValidatorSet(Out v, BecFields b, Predicate<BecFields> validBgc) {
    v.add(LegacyValidators.required("bgcZoneCode", b.bgcZoneCode(), "Bgc Zone"));
    // BecFields values are trimmed and non-null: its chain / fill checks are this form's.
    v.add(b.alphaNumericChain());
    v.add(b.fieldFill());
    if (!blank(b.bgcZoneCode()) && !validBgc.test(b)) {
      v.add(RuleViolation.fieldError("bgcZoneCode", "results.web.error.invalid.value", "Bec/Bgc Combination"));
    }
  }

  /**
   * The obligation validators (:701-713). The No Regen fields carry the "(Freegrow)" labels, as legacy (M2).
   * {@code GreaterThanLessThanValidator(equalAllowed, not required, requireBothFields=false)}.
   */
  static void offsets(Out v, SuForm f, boolean fromAdd) {
    v.add(LegacyValidators.integer("regenDelayOffsetYrs", f.regenDelayOffsetYrs(), "Regen", false, true));
    v.add(LegacyValidators.floatRange("regenDelayOffsetYrs", f.regenDelayOffsetYrs(), "Regen", 0, 99, false));
    v.add(LegacyValidators.integer("noRegenEarlyOffsetYrs", f.noRegenEarlyOffsetYrs(), "Early (Freegrow)", false,
        true));
    v.add(regenOffsetFieldsRequired(f, fromAdd));
    v.add(LegacyValidators.floatRange("noRegenEarlyOffsetYrs", f.noRegenEarlyOffsetYrs(), "Early (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.integer("freeGrowEarlyOffsetYrs", f.freeGrowEarlyOffsetYrs(), "Early (Freegrow)", false,
        true));
    v.add(LegacyValidators.floatRange("freeGrowEarlyOffsetYrs", f.freeGrowEarlyOffsetYrs(), "Early (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.integer("noRegenLateOffsetYrs", f.noRegenLateOffsetYrs(), "Late (Freegrow)", false, true));
    v.add(LegacyValidators.floatRange("noRegenLateOffsetYrs", f.noRegenLateOffsetYrs(), "Late (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.greaterOrEqual("noRegenLateOffsetYrs", f.noRegenEarlyOffsetYrs(), f.noRegenLateOffsetYrs(),
        "Late (Freegrow)", "Early (Freegrow)"));
    v.add(LegacyValidators.integer("freeGrowLateOffsetYrs", f.freeGrowLateOffsetYrs(), "Late (Freegrow)", false,
        true));
    v.add(LegacyValidators.floatRange("freeGrowLateOffsetYrs", f.freeGrowLateOffsetYrs(), "Late (Freegrow)", 0, 99,
        false));
    v.add(LegacyValidators.greaterOrEqual("freeGrowLateOffsetYrs", f.freeGrowEarlyOffsetYrs(), f.freeGrowLateOffsetYrs(),
        "Late (Freegrow)", "Early (Freegrow)"));
  }

  /**
   * {@code regenOffsetFieldsRequired} (:218-250): checked unless an SU is being added with a regime. "N" needs
   * the No Regen late value; "Y" needs Regen Delay and Free Growing Late. (312 differs: register R12.)
   */
  static RuleViolation regenOffsetFieldsRequired(SuForm f, boolean fromAdd) {
    if (blank(f.newStandardsRegimeId()) || !fromAdd) {
      String ind = nz(f.regenObligationInd());
      if ("N".equals(ind)) {
        if (blank(f.noRegenLateOffsetYrs())) {
          return RuleViolation.fieldError("noRegenLateOffsetYrs", "results.web.results505.noRegen.required");
        }
      } else if ("Y".equals(ind)
          && (blank(f.regenDelayOffsetYrs()) || blank(f.freeGrowLateOffsetYrs()))) {
        return RuleViolation.fieldError("regenDelayOffsetYrs", "results.web.results505.Regen.required");
      }
    }
    return null;
  }

  // ── Save Layer ───────────────────────────────────────────────────────

  /** The Save Layer validators in registration order (:715-737). */
  public static List<RuleViolation> saveLayer(LayerForm l) {
    Out v = new Out();
    v.add(LegacyValidators.integer("targetStocking", l.targetStocking(), "Well Spaced Trees (Target)", false, true));
    v.add(LegacyValidators.floatField("minHorizontalDistance", l.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", false));
    v.add(LegacyValidators.decimalPlaces("minHorizontalDistance", l.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", DECIMALS, 1));
    v.add(LegacyValidators.floatRange("minHorizontalDistance", l.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", 0.1, 99.9, false));
    v.add(LegacyValidators.integer("minPrefStockingStandard", l.minPrefStockingStandard(),
        "Well Spaced Trees (Min Pref)", false, true));
    v.add(LegacyValidators.integer("minStockingStandard", l.minStockingStandard(), "Well Spaced Trees (Min)", false,
        true));
    v.add(LegacyValidators.integer("residualBasalArea", l.residualBasalArea(), "Residual Basal Area", false, true));
    v.add(LegacyValidators.integer("minPostSpacing", l.minPostSpacing(), "Post Spacing Density (Min)", false, true));
    v.add(LegacyValidators.integer("maxPostSpacing", l.maxPostSpacing(), "Post Spacing Density (Max)", false, true));
    v.add(LegacyValidators.greaterOrEqual("maxPostSpacing", l.minPostSpacing(), l.maxPostSpacing(), "Post Density (Max)",
        "Post Density (Min)"));
    v.add(LegacyValidators.integer("maxConifer", l.maxConifer(), "Max Coniferous", false, true));
    v.add(heightRelativeCombo(l));
    v.add(LegacyValidators.integer("hghtRelativeToComp", l.hghtRelativeToComp(), "Height Relative to Comp", false,
        true));
    if (!blank(l.hghtRelativeToComp()) && !blank(l.treeSizeUnitCode())) {
      v.add(LegacyValidators.integerLimits("hghtRelativeToComp", l.hghtRelativeToComp(), "Height Relative to Comp", 0, 999));
    }
    v.add(LegacyValidators.integerLimits("targetStocking", l.targetStocking(), "Well Spaced Trees (Target)", 0, 99999));
    v.add(LegacyValidators.integerLimits("minPrefStockingStandard", l.minPrefStockingStandard(), "Well Spaced Trees (Min Pref)", 0,
        99999));
    v.add(LegacyValidators.integerLimits("minStockingStandard", l.minStockingStandard(), "Well Spaced Trees (Min)", 0, 99999));
    v.add(LegacyValidators.integerLimits("residualBasalArea", l.residualBasalArea(), "Residual Basal Area", 0, 99999));
    v.add(LegacyValidators.integerLimits("minPostSpacing", l.minPostSpacing(), "Post Spacing Density (Min)", 0, 99999));
    v.add(LegacyValidators.integerLimits("maxPostSpacing", l.maxPostSpacing(), "Post Spacing Density (Max)", 0, 99999));
    v.add(LegacyValidators.integerLimits("maxConifer", l.maxConifer(), "Max Coniferous", 0, 99999));
    return violations(v);
  }

  /** {@code heightRelativeCombo}: ANDFieldValidator with {@code results.web.error.fieldcombo}, not required. */
  static RuleViolation heightRelativeCombo(LayerForm l) {
    return LegacyValidators.andFields("hghtRelativeToComp", List.of(nz(l.hghtRelativeToComp()), nz(l.treeSizeUnitCode())),
        List.of("Height Relative to Comp", "Height Relative to Comp (Unit)"), "results.web.error.fieldcombo");
  }

  // ── Delete Layer / Copy Layers ───────────────────────────────────────

  /** {@code noPrefferedChildrenLayerDelete}, {@code noAcceptableChildrenLayerDelete} (:253-279). */
  public static List<RuleViolation> deleteLayer(int preferredCount, int acceptableCount) {
    Out v = new Out();
    if (preferredCount > 0) v.add(RuleViolation.error("results.web.error.usr.no.pref.species.allowed.for.delete"));
    if (acceptableCount > 0) v.add(RuleViolation.error("results.web.error.usr.no.acc.species.allowed.for.delete"));
    return violations(v);
  }

  /**
   * {@code allowCopyValidator} then {@code copyLayerMinHeightReq} (:206-217, :509-556): no box checked; copying to
   * layer 4 when a species of the shown layer has no Min Height (openings approved from 1994-04-01, or not yet).
   */
  public static List<RuleViolation> copyLayers(List<String> targets, String approveDate, boolean speciesWithoutHeight) {
    Out v = new Out();
    if (targets == null || targets.isEmpty()) {
      v.add(RuleViolation.error("results.web.error.usr.entry.empty.copy.list"));
    } else if (heightRequiredByApproval(approveDate) && targets.contains("4") && speciesWithoutHeight) {
      v.add(RuleViolation.error("results.web.usr.database.species.layer4MinHeightReq"));
    }
    return violations(v);
  }

  // ── Save Preferred / Save Acceptable ─────────────────────────────────

  /** Save Preferred (:745-749) or Save Acceptable (:751-755), in their (different) registration orders. */
  public static List<RuleViolation> saveSpecies(boolean preferred, String layerCode, String speciesCode,
      String minHeight, String approveDate) {
    String list = preferred ? "Preferred" : "Acceptable";
    String hLabel = list + " Min Height";
    Out v = new Out();
    RuleViolation mandatory = LegacyValidators.required("silvTreeSpeciesCodeNew", speciesCode, list + " Species");
    RuleViolation decimals = LegacyValidators.decimalPlaces("minHeight", minHeight, hLabel, DECIMALS, 1);
    if (preferred) {
      v.add(mandatory).add(decimals);
    } else {
      v.add(decimals).add(mandatory);
    }
    v.add(minHeightRequired(layerCode, minHeight, approveDate, hLabel));
    v.add(LegacyValidators.floatField("minHeight", minHeight, hLabel, false));
    v.add(LegacyValidators.floatRange("minHeight", minHeight, hLabel, 0.0, 99.9, false));
    return violations(v);
  }

  /** {@code preferredMinHeightRequired} / {@code acceptableMinHeightRequired} (:347-377): layer 4 or I. */
  static RuleViolation minHeightRequired(String layerCode, String minHeight, String approveDate, String label) {
    if (!blank(layerCode) && blank(minHeight) && heightRequiredByApproval(approveDate)
        && ("4".equals(layerCode) || "I".equals(layerCode))) {
      return RuleViolation.fieldError("minHeight", "sil.error.usr.required", label);
    }
    return null;
  }

  // ── Save Comment ─────────────────────────────────────────────────────

  /** {@code rationaleCommentLength} (:493-506): "{title} Rationale may not exceed 1950 characters.". */
  public static List<RuleViolation> saveComment(Su311Mode mode, String text) {
    if (!blank(text) && text.length() > RATIONALE_MAX) {
      return List.of(RuleViolation.fieldError("commentText", "results.web.error.invalid.length",
          mode.title() + " Rationale", Integer.toString(RATIONALE_MAX)));
    }
    return List.of();
  }

  // ── shared ───────────────────────────────────────────────────────────

  /**
   * {@code openingApprovalDateGreaterThenSpeciesReqDate} (:1456-1482): true when the opening has no approve date
   * or it is on or after 1994-04-01.
   */
  static boolean heightRequiredByApproval(String approveDate) {
    if (blank(approveDate)) return true;
    LocalDate d = LegacyValidators.parse(approveDate.length() > 10 ? approveDate.substring(0, 10) : approveDate);
    return d == null || !d.isBefore(SPECIES_HEIGHT_REQUIRED_FROM);
  }

  private static List<RuleViolation> violations(Out v) {
    return List.copyOf(v.list);
  }

  /** Collects violations in order (legacy FormValidator showed every failing validator's message). */
  static final class Out {
    final List<RuleViolation> list = new ArrayList<>();

    Out add(RuleViolation r) {
      if (r != null) list.add(r);
      return this;
    }
  }

  static boolean blank(String s) {
    return s == null || s.trim().isEmpty();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }
}
