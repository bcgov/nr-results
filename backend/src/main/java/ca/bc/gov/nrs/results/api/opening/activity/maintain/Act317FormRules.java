package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The Java validators of RESULTS317 Save, in legacy registration order
 * ({@code Results317ValidationManager.initValidators}, R317VM 129-337; docs/legacy/business-rules-java.md
 * "Results317", rules S1-S47), then the planting stock rows ({@code Results317MntActRsltsForm.validate},
 * R317F 814-894, rules P1-P12). Each {@code addValidator} gives at most one error; a chain stops at its first
 * error; every registration runs. Pure functions: the caller passes the opening NAR text, the code lists and
 * today.
 *
 * <p>Kept from legacy (register R10 / R15): the Total Stems rule is tied to base {@code PS} (never a 317 base);
 * the base-specific validators run for any base whenever the field has a value; NAR caps are skipped when the
 * tombstone NAR is blank or not a number; the species expiry validator is not installed.
 */
public final class Act317FormRules {

  /** Fund sources whose completed activities need an Actual Cost (cr009, R317F 248-258). */
  static final Set<String> COST_REQUIRED_FUNDS = Set.of("FRP", "FTL", "FTM", "GFS");

  static final String REQUIRED = "sil.error.usr.required";
  static final String MAX_DECIMALS = "results.web.error.maxDecimalsExceeded";

  private Act317FormRules() {}

  /** The code lists the expiry validators check, and the values the form was loaded with (exempt). */
  public record Codes(Function<String, List<CodeEntry>> lists, Act317Views.Activity loaded) {}

  /** All Save errors: the activity validators then the planting stock rows (all go to the same list in legacy). */
  public static List<RuleViolation> validate(Act317Form f, String narArea, Codes codes, LocalDate today) {
    List<RuleViolation> out = new ArrayList<>(activity(f, narArea, codes, today));
    out.addAll(rows(f));
    return out;
  }

  /** The activity-level validators S1-S47. */
  static List<RuleViolation> activity(Act317Form f, String narArea, Codes codes, LocalDate today) {
    List<RuleViolation> v = new ArrayList<>();
    // chain [actBaseRequired, checkActBaseValidator] (S1, S2)
    RuleViolation base = LegacyValidators.required("silvBaseCode", f.silvBaseCode(), "Activity Base");
    if (base == null && "DN".equals(f.silvBaseCode())) {
      base = RuleViolation.fieldError("silvBaseCode", "results.web.error.user.cannotBeEntered.specific",
          "Activity Base", "DN");
    }
    add(v, base);
    add(v, actualCostRequired(f)); // S3
    if (f.plannedDate().isEmpty() && f.completionDate().isEmpty()) { // S4 ORFieldValidator
      v.add(RuleViolation.fieldError("plannedDate", "sil.error.usr.field.or", "Planned Date ", "Completion Date "));
    }
    add(v, LegacyValidators.date("completionDate", f.completionDate(), "sil.error.usr.date.format.general",
        "Completion Date ", "YYYY-MM-DD", false)); // S5
    add(v, completionNotFuture(f, today)); // S6
    add(v, LegacyValidators.date("plannedDate", f.plannedDate(), "sil.error.usr.date.format.general",
        "Planned Date ", "YYYY-MM-DD", false)); // S7
    add(v, yearRange("completionDate", f.completionDate(), "Completion Date Year")); // S8
    add(v, yearRange("plannedDate", f.plannedDate(), "Planned Date Year")); // S9
    add(v, duplicateObjectives(f)); // S10
    // S11-S13 and S14-S16: separate registrations (not chains)
    add(v, LegacyValidators.floatField("treatmentAmount", f.treatmentAmount(), "Treated Amount", false));
    add(v, LegacyValidators.decimalPlaces("treatmentAmount", f.treatmentAmount(), "Treated Amount", MAX_DECIMALS, 1));
    add(v, LegacyValidators.floatRange("treatmentAmount", f.treatmentAmount(), "Treated Amount", 0.1, 9999999999.9,
        false));
    add(v, LegacyValidators.floatField("plannedTreatmentAmount", f.plannedTreatmentAmount(), "Planned Amount", false));
    add(v, LegacyValidators.decimalPlaces("plannedTreatmentAmount", f.plannedTreatmentAmount(), "Planned Amount",
        MAX_DECIMALS, 1));
    add(v, LegacyValidators.floatRange("plannedTreatmentAmount", f.plannedTreatmentAmount(), "Planned Amount", 0.1,
        9999999999.9, false));
    if (!f.completionDate().isBlank() && f.silvFundSourceCode().isBlank()) { // S17
      v.add(RuleViolation.fieldError("silvFundSourceCode", REQUIRED, "Funding Source"));
    }
    add(v, LegacyValidators.integerLimits("plannedTreatmentCost", f.plannedTreatmentCost(), "Planned Costs ($)", 0,
        999999999)); // S18
    add(v, LegacyValidators.integer("plannedTreatmentCost", f.plannedTreatmentCost(), "Planned Costs ($)", false,
        false)); // S19
    add(v, LegacyValidators.integerLimits("actualTreatmentCost", f.actualTreatmentCost(), "Actual Costs ($)", 0,
        999999999)); // S20
    add(v, LegacyValidators.integer("actualTreatmentCost", f.actualTreatmentCost(), "Actual Costs ($)", false,
        false)); // S21
    if (f.plannedDate().isEmpty() != f.plannedTreatmentAmount().isEmpty()) { // S22 (PlannedDateAndAmount)
      v.add(RuleViolation.fieldError("plannedDate", "sil.error.usr.field.and", "Planned Date", "Planned Amount"));
    }
    if (f.completionDate().isEmpty() != f.treatmentAmount().isEmpty()) { // S23 (ActualDateAndAmount)
      v.add(RuleViolation.fieldError("completionDate", "sil.error.usr.field.and", "Completion Date",
          "Treated Amount"));
    }
    if (f.plannedDate().isEmpty() && !f.plannedTreatmentCost().isEmpty()) { // S24
      v.add(RuleViolation.fieldError("plannedTreatmentCost", "sil.error.usr.field.onlyif", "Planned Date",
          "Planned Cost($)"));
    }
    if (f.completionDate().isEmpty() && !f.actualTreatmentCost().isEmpty()) { // S25
      v.add(RuleViolation.fieldError("actualTreatmentCost", "sil.error.usr.field.onlyif", "Completion Date",
          "Actual Cost($)"));
    }
    add(v, projectId(f.projectId(), "Project Id")); // S26
    if (f.planting() && "Y".equals(f.resultsInd()) && f.completionDate().trim().isEmpty()) { // S27
      v.add(RuleViolation.fieldError("completionDate", REQUIRED, "Completion Date"));
    }
    add(v, stemsTotalRequired(f)); // S28
    if (!f.interTreeMinDistance().isEmpty() && f.interTreeTargetDistance().isEmpty()) { // S29
      v.add(RuleViolation.fieldError("interTreeTargetDistance", "results.web.error.activity.intertreeTarget.required"));
    }
    if (!f.surveyMinPlotsPerStratum().isEmpty() && f.surveyNumPlots().isEmpty()) { // S30
      v.add(RuleViolation.fieldError("surveyNumPlots", "results.web.error.activity.noOfPlots.required"));
    }
    add(v, totalNumberPlanted(f, narArea)); // S31, S32
    add(v, floatChain("interTreeTargetDistance", f.interTreeTargetDistance(), "Inter-tree Spacing")); // S33
    add(v, floatChain("interTreeMinDistance", f.interTreeMinDistance(), "Minimum Accept. Inter-tree Spacing")); // S34
    add(v, intChain("minAcceptableDensity", f.minAcceptableDensity(), "Minimum Accept. Density", 1, 9999)); // S35
    add(v, plantingStockRequired(f)); // S36
    add(v, floatChain("interTreeVariation", f.interTreeVariation(), "Inter-tree Distance Variation")); // S37
    add(v, intChain("maxTreesPerPlot", f.maxTreesPerPlot(), "Allowable Trees Per Plot", 1, 99)); // S38
    add(v, intChain("maxTreesPerHa", f.maxTreesPerHa(), "Allowable Trees Per Ha", 1, 9999)); // S39
    add(v, intChain("totalStemsPerHa", f.totalStemsPerHa(), "Total Stems per Ha", 0, 9999)); // S40
    add(v, intChain("stemsToPrune", f.stemsToPrune(), "Stems per Ha to Prune", 1, 9999)); // S41
    add(v, floatChain("pruneHeight", f.pruneHeight(), "Prune Height")); // S42
    add(v, intChain("pruningMinCrownPct", f.pruningMinCrownPct(), "Minimum % Live Crown", 0, 100)); // S43
    add(v, intChain("targetPreparedSpots", f.targetPreparedSpots(), "Target Prepared Spots Per Ha", 0, 9999)); // S44
    add(v, intChain("surveyNumPlots", f.surveyNumPlots(), "Survey Number Plots", 0, 9999)); // S45
    add(v, intChain("surveyMinPlotsPerStratum", f.surveyMinPlotsPerStratum(), "Survey Minimum Plots Per Stratum", 0,
        99)); // S46
    expired(v, f, codes, today); // S47
    return v;
  }

  /**
   * S3 {@code ResultsConditionalRequiredFieldValidator}: active only when the fund is FRP / FTL / FTM / GFS (any
   * case) and the activity is completed ({@code newActivityType} COMPLETE or a completion date).
   */
  static RuleViolation actualCostRequired(Act317Form f) {
    boolean completed = "COMPLETE".equalsIgnoreCase(f.newActivityType()) || !f.completionDate().isBlank();
    boolean fund = COST_REQUIRED_FUNDS.contains(f.silvFundSourceCode().toUpperCase(java.util.Locale.ROOT));
    if (fund && completed && f.actualTreatmentCost().isEmpty()) {
      return RuleViolation.fieldError("actualTreatmentCost", REQUIRED, "Actual Cost");
    }
    return null;
  }

  /** S6 {@code CompletionDateLessThanCurrentDate}: an unparseable date gives no error. */
  static RuleViolation completionNotFuture(Act317Form f, LocalDate today) {
    if (f.completionDate().isEmpty()) return null;
    LocalDate d = LegacyValidators.parse(f.completionDate());
    if (d == null || !d.isAfter(today)) return null;
    return RuleViolation.fieldError("completionDate", "sil.error.usr.field.lessthanequal", "Completion Date",
        "Today's Date");
  }

  /** S8/S9 {@code ResultsDateYearValidator}: length at least 10, the first 4 characters as the year. */
  static RuleViolation yearRange(String field, String value, String label) {
    if (value.isEmpty() || value.length() < 10) return null;
    try {
      int year = Integer.parseInt(value.substring(0, 4));
      if (year < 1900 || year > 2050) return RuleViolation.fieldError(field, "sil.error.usr.field.range", label,
          "1900", "2050");
    } catch (NumberFormatException e) {
      // the date validator reports it
    }
    return null;
  }

  /** S10 {@code DupObjectivesValidator}: case-sensitive (R13). */
  static RuleViolation duplicateObjectives(Act317Form f) {
    String a = f.silvObjectiveCode1();
    String b = f.silvObjectiveCode2();
    String c = f.silvObjectiveCode3();
    boolean dup = (!a.isEmpty() && !b.isEmpty() && a.equals(b)) || (!a.isEmpty() && !c.isEmpty() && a.equals(c))
        || (!b.isEmpty() && !c.isEmpty() && b.equals(c));
    return dup ? RuleViolation.fieldError("silvObjectiveCode1", "sil.error.usr.field.duplicateEntries",
        "Objective Codes") : null;
  }

  /**
   * S26 {@code ProjectIdValidator} (not all required) over {@code ProjectBeanKey}: base = chars 1-2, year 3-6,
   * org unit 7-9, sequence 10+; partial parts and wrong character classes.
   */
  static RuleViolation projectId(String id, String label) {
    if (id == null || id.isEmpty()) return null;
    String base = id.substring(0, Math.min(2, id.length()));
    String year = id.length() > 2 ? id.substring(2, Math.min(6, id.length())) : "";
    String org = id.length() > 6 ? id.substring(6, Math.min(9, id.length())) : "";
    String seq = id.length() > 9 ? id.substring(9) : "";
    String partial = "results.web.error.usr.field.partialProjectId";
    if (!base.isEmpty()) {
      if (base.length() < 2) return RuleViolation.fieldError("projectId", partial, label);
      if (!all(base, Character::isLetter)) {
        return RuleViolation.fieldError("projectId", "results.web.error.usr.char.type", label + " (Base Code)");
      }
    }
    if (!year.isEmpty()) {
      if (year.length() < 4) return RuleViolation.fieldError("projectId", partial, label);
      try {
        Integer.parseInt(year);
      } catch (NumberFormatException e) {
        return RuleViolation.fieldError("projectId", "sil.error.usr.numeric.type", label + " (Year)");
      }
    }
    if (!org.isEmpty()) {
      if (org.length() < 3) return RuleViolation.fieldError("projectId", partial, label);
      if (!all(org, Character::isLetter)) {
        return RuleViolation.fieldError("projectId", "results.web.error.usr.char.type", label + " (Org Unit)");
      }
    }
    if (!seq.isEmpty() && !all(seq, Character::isLetterOrDigit)) {
      return RuleViolation.fieldError("projectId", "sil.error.usr.field.notAlphaNumeric", label + " (Sequence)");
    }
    return null;
  }

  /** S28 {@code StemsPerHaTotalRequiredValidator}: base "PS" (sic, R10). */
  static RuleViolation stemsTotalRequired(Act317Form f) {
    boolean other = !(f.pruningMinCrownPct().isEmpty() && f.stemsToPrune().isEmpty() && f.pruneHeight().isEmpty()
        && f.interTreeMinDistance().isEmpty() && f.interTreeTargetDistance().isEmpty());
    if ("PS".equals(f.silvBaseCode()) && f.totalStemsPerHa().isEmpty() && other) {
      return RuleViolation.fieldError("totalStemsPerHa", "results.web.error.activity.stemsTotal.required");
    }
    return null;
  }

  /**
   * S31/S32 {@code TotalNumberPlantedValidator}: running total of the rows' Number Planted; PL over
   * {@code float(NAR) * 3000}, DS over 99999. A NAR or a row that is not a number ends the check silently.
   */
  static RuleViolation totalNumberPlanted(Act317Form f, String narArea) {
    if (!f.planting()) return null;
    try {
      float nar3000 = Float.parseFloat(narArea == null ? "" : narArea) * 3000;
      int total = 0;
      for (Act317Form.Row r : f.rows()) {
        if (r.numberPlanted().isBlank()) continue;
        total += Integer.parseInt(r.numberPlanted());
        if ("PL".equals(f.silvBaseCode()) && total > nar3000) {
          return RuleViolation.error("results.web.error.activity.total_planted.exceeds.nar");
        }
        if ("DS".equals(f.silvBaseCode()) && total > 99999) {
          return RuleViolation.error("results.web.error.activity.total_planted.exceeds");
        }
      }
    } catch (NumberFormatException | NullPointerException e) {
      return null;
    }
    return null;
  }

  /** S36 {@code PlantingStockRecordRequired}: completed PL needs a row unless technique CG / SE or method LAYOT. */
  static RuleViolation plantingStockRequired(Act317Form f) {
    if ("PL".equals(f.silvBaseCode()) && !allowZero(f) && !f.completionDate().isBlank() && f.rows().isEmpty()) {
      return RuleViolation.error("results.web.error.seedlot.record.required");
    }
    return null;
  }

  /** R317F 817-834: PL (any case) with technique CG / SE or method LAYOT. */
  static boolean allowZero(Act317Form f) {
    return "PL".equalsIgnoreCase(f.silvBaseCode())
        && ("CG".equals(f.silvTechniqueCode()) || "SE".equals(f.silvTechniqueCode())
        || "LAYOT".equals(f.silvMethodCode()));
  }

  /** S47 the seven {@code CodeExpiryValidator}s (species not installed: R317F 290). */
  static void expired(List<RuleViolation> v, Act317Form f, Codes codes, LocalDate today) {
    Act317Views.Activity l = codes.loaded();
    add(v, expiry("silvBaseCode", f.silvBaseCode(), "Activity Base Codes", l == null ? "" : l.silvBaseCode(),
        codes, "results.lookup.baseCodes", today));
    add(v, expiry("silvTechniqueCode", f.silvTechniqueCode(), "Technique Codes",
        l == null ? "" : l.silvTechniqueCode(), codes, "results.lookup.techniqueCodes", today));
    add(v, expiry("silvMethodCode", f.silvMethodCode(), "Method Codes", l == null ? "" : l.silvMethodCode(), codes,
        "results.lookup.methodCodes", today));
    add(v, expiry("silvObjectiveCode1", f.silvObjectiveCode1(), "Objective Codes 1",
        l == null ? "" : l.silvObjectiveCode1(), codes, "results.lookup.silvObjectiveCodes", today));
    add(v, expiry("silvObjectiveCode2", f.silvObjectiveCode2(), "Objective Codes 2",
        l == null ? "" : l.silvObjectiveCode2(), codes, "results.lookup.silvObjectiveCodes", today));
    add(v, expiry("silvObjectiveCode3", f.silvObjectiveCode3(), "Objective Codes 3",
        l == null ? "" : l.silvObjectiveCode3(), codes, "results.lookup.silvObjectiveCodes", today));
    add(v, expiry("silvFundSourceCode", f.silvFundSourceCode(), "Fund Source Codes",
        l == null ? "" : l.silvFundSourceCode(), codes, "results.lookup.silvFundSrceCodes", today));
  }

  private static RuleViolation expiry(String field, String value, String label, String exempt, Codes codes,
      String list, LocalDate today) {
    if (value.isEmpty()) return null;
    return LegacyValidators.codeExpiry(field, value, label, exempt, codes.lists().apply(list), today);
  }

  // ── planting stock rows (P1-P12) ──────────────────────────────────────

  /** Every check for every row, no chaining; labels "Row n: ...", n = 1-based position among the kept rows. */
  static List<RuleViolation> rows(Act317Form f) {
    List<RuleViolation> v = new ArrayList<>();
    boolean allowZero = allowZero(f);
    int n = 0;
    for (Act317Form.Row r : f.rows()) {
      n++;
      String row = "Row " + n + ": ";
      add(v, LegacyValidators.required("plantingStock", r.silvTreeSpeciesCode(), row + "Species")); // P1
      add(v, LegacyValidators.integer("plantingStock", r.numberPlanted(), row + "Number Planted", false, false)); // P2
      add(v, plantedNumber(r, allowZero, row)); // P3, P4
      add(v, LegacyValidators.integer("plantingStock", r.plantedNoBeyondXferLimit(),
          row + "Number Beyond Transfer Limit", false, false)); // P5
      add(v, LegacyValidators.integerLimits("plantingStock", r.plantedNoBeyondXferLimit(),
          row + "Number Beyond Transfer Limit", 0, 9999999999L)); // P6
      RuleViolation planted = LegacyValidators.required("plantingStock", r.numberPlanted(), row + "Number Planted");
      add(v, planted != null ? planted : LegacyValidators.greaterOrEqual("plantingStock",
          r.plantedNoBeyondXferLimit(), r.numberPlanted(), row + "Number Planted",
          "Number Beyond Transfer Limit")); // P7, P8
      add(v, lotNumber(r.seedlotNumber(), row + "Lot")); // P9
      add(v, LegacyValidators.floatField("plantingStock", r.bidPricePerTree(), row + "Bid Price Per Tree", false)); // P10
      add(v, LegacyValidators.floatRange("plantingStock", r.bidPricePerTree(), row + "Bid Price Per Tree", 0.1, 9.9999,
          false)); // P11
      if (!f.completionDate().isBlank() && r.seedlotNumber().isBlank() && r.sparRequestId().isBlank()) { // P12
        v.add(RuleViolation.fieldError("plantingStock", "results.web.error.seedlot.required", Integer.toString(n)));
      }
    }
    return v;
  }

  /** {@code plantingStockPlantedNumberValidator}: negative, or 0 unless allowed; not a number gives nothing. */
  static RuleViolation plantedNumber(Act317Form.Row r, boolean allowZero, String row) {
    try {
      int n = Integer.parseInt(r.numberPlanted());
      if (n < 0) return RuleViolation.fieldError("plantingStock", "sil.error.usr.numeric.negativeNotAllowed",
          row + "Number Planted");
      if (n == 0 && !allowZero) return RuleViolation.fieldError("plantingStock", "sil.error.usr.field.greaterthan",
          row + "Number Planted", "0");
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /**
   * {@code LotNumberValidator} (not veglot-only): empty passes; an integer passes; otherwise a letter followed by
   * digits only.
   */
  static RuleViolation lotNumber(String v, String label) {
    if (v.isEmpty() || Act317Form.isInteger(v)) return null;
    boolean ok = Character.isLetter(v.charAt(0)) && all(v.substring(1), Character::isDigit);
    return ok ? null : RuleViolation.fieldError("plantingStock", "sil.error.usr.lot_id.general", label);
  }

  // ── helpers ───────────────────────────────────────────────────────────

  /** float → range [0.0, 99.9] → 1 decimal, first error wins. */
  static RuleViolation floatChain(String field, String value, String label) {
    RuleViolation e = LegacyValidators.floatField(field, value, label, false);
    if (e == null) e = LegacyValidators.floatRange(field, value, label, 0.0, 99.9, false);
    if (e == null) e = LegacyValidators.decimalPlaces(field, value, label, MAX_DECIMALS, 1);
    return e;
  }

  /** integer → limits, first error wins. */
  static RuleViolation intChain(String field, String value, String label, long min, long max) {
    RuleViolation e = LegacyValidators.integer(field, value, label, false, false);
    return e != null ? e : LegacyValidators.integerLimits(field, value, label, min, max);
  }

  private static boolean all(String s, java.util.function.IntPredicate p) {
    return s.chars().allMatch(p);
  }

  private static void add(List<RuleViolation> v, RuleViolation e) {
    if (e != null) v.add(e);
  }
}
