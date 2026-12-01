package ca.bc.gov.nrs.results.api.admin.activitycodes;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * RESULTS510 rules: the validators of {@code Results510ActivityMaintForm.initValidators} (docs/legacy/screens.md
 * AD510), in the order the form added them, then the {@code RESULTS_510_ACTIVITY_MAINT.ADD/CHANGE} duplicate check.
 */
final class Act510Rules {

  static final String REQUIRED = "sil.error.usr.required";
  static final String DUPLICATE_COMBO = "results.web.usr.database.record.duplicate.combo";

  /**
   * Largest unit cost that fits {@code ESTIMATED_UNIT_COST NUMBER(9,2)}. Legacy validated
   * {@code FloatRangeValidator(0.0, 99999999.99)}, one digit more than the column holds, so 10,000,000 to
   * 99,999,999.99 passed the form and failed in Oracle (ORA-01438, a stack-trace page). Fixed: the range is the
   * column's.
   */
  static final double MAX_UNIT_COST = 9999999.99;

  private Act510Rules() {}

  /** The four legacy code lists of the form (base, technique, method, UOM). */
  record Lists(List<CodeEntry> base, List<CodeEntry> technique, List<CodeEntry> method, List<CodeEntry> uom) {}

  /** Go: {@code RequiredFieldValidator(this, "p_silv_base_code", "Base")} - "Base is mandatory.". */
  static RuleViolation goBaseRequired(String base) {
    return LegacyValidators.required("searchBaseCode", base, "Base");
  }

  /**
   * Save, in the form's order: Base, UOM and Estimated Unit Cost required; Base expired; "Technique must be entered
   * when Method is entered."; Technique, Method and UOM expired; Unit Cost range. Every validator reports.
   *
   * <p>The {@code CodeExpiryValidator}s exempt the value the edit row was loaded with ({@code setBean}): "" for a
   * new xref, the stored codes for an Update (then unchanged: the selects were disabled).
   *
   * <p>Fixes (the API accepts any text, legacy relied on the selects and on Oracle): a blank-but-not-empty unit
   * cost is mandatory (legacy {@code TO_NUMBER('  ')} hit NOT NULL); a non-numeric one is "Unit Cost must be
   * numeric." (legacy ORA-01722); a code that is in no list is "Invalid {0}." (legacy ORA-02291).
   */
  static void saveRules(Violations v, Act510SaveRequest r, Act510SaveRequest exempt, Lists lists, LocalDate today) {
    String base = s(r.silvBaseCode());
    String tech = s(r.silvTechniqueCode());
    String method = s(r.silvMethodCode());
    String uom = s(r.silvActivityMeasureCode());
    String cost = r.estimatedUnitCost() == null ? "" : r.estimatedUnitCost();

    v.add(LegacyValidators.required("silvBaseCode", base, "Base"));
    v.add(LegacyValidators.required("silvActivityMeasureCode", uom, "UOM"));
    v.add(LegacyValidators.required("estimatedUnitCost", cost.trim(), "Estimated Unit Cost"));
    v.add(LegacyValidators.codeExpiry("silvBaseCode", base, "Base Codes", s(exempt.silvBaseCode()), lists.base(),
        today));
    v.add(techniqueForMethod(tech, method));
    v.add(LegacyValidators.codeExpiry("silvTechniqueCode", tech, "Technique Codes", s(exempt.silvTechniqueCode()),
        lists.technique(), today));
    v.add(LegacyValidators.codeExpiry("silvMethodCode", method, "Method Codes", s(exempt.silvMethodCode()),
        lists.method(), today));
    v.add(LegacyValidators.codeExpiry("silvActivityMeasureCode", uom, "UOM Codes",
        s(exempt.silvActivityMeasureCode()), lists.uom(), today));
    v.add(LegacyValidators.floatRange("estimatedUnitCost", cost, "Unit Cost", 0.0, MAX_UNIT_COST, false));
    v.add(numeric(cost));
    v.add(known("silvBaseCode", base, "Base", lists.base()));
    v.add(known("silvTechniqueCode", tech, "Technique", lists.technique()));
    v.add(known("silvMethodCode", method, "Method", lists.method()));
    v.add(known("silvActivityMeasureCode", uom, "UOM", lists.uom()));
  }

  /** {@code techMethodRequiredValidator}: {@code sil.error.usr.mandatory("Technique", "Method", "entered")}. */
  static RuleViolation techniqueForMethod(String tech, String method) {
    if (!method.isEmpty() && tech.isEmpty()) {
      return RuleViolation.fieldError("silvTechniqueCode", "sil.error.usr.mandatory", "Technique", "Method",
          "entered");
    }
    return null;
  }

  /** The unit cost as Oracle stores it, or null when it is not a plain number. */
  static BigDecimal unitCost(String cost) {
    if (cost == null || cost.isBlank()) return null;
    try {
      return new BigDecimal(cost.trim()).setScale(2, java.math.RoundingMode.HALF_UP);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static RuleViolation numeric(String cost) {
    if (cost == null || cost.isBlank() || unitCost(cost) != null) return null;
    return RuleViolation.fieldError("estimatedUnitCost", "sil.error.usr.numeric.float.type", "Unit Cost");
  }

  static RuleViolation known(String field, String value, String label, List<CodeEntry> list) {
    if (value.isEmpty() || list.stream().anyMatch(c -> value.equals(c.code()))) return null;
    return RuleViolation.fieldError(field, "results.web.error.invalid.value", label);
  }

  /** {@code ADD}: a row with the same base and NVL'd technique and method exists. */
  static RuleViolation duplicateCombo(boolean exists) {
    return exists ? RuleViolation.error(DUPLICATE_COMBO) : null;
  }

  static String s(String v) {
    return v == null ? "" : v;
  }
}
