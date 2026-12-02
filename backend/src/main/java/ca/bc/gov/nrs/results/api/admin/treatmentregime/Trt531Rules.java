package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * RESULTS531 rules: {@code TreatmentRegimeDetailsValidationManager} (TRDVM) and
 * {@code Results531TreatmentRegimeDetailsForm} (R531F) (docs/legacy/business-rules-java.md TD1-TD10), then the
 * activity package {@code RESULTS_TREAT_REGIME_ACTIVITY.validate} (V9.00900 body 368-434).
 */
final class Trt531Rules {

  static final String REQUIRED = "sil.error.usr.required";
  static final String INT_TYPE = "sil.error.usr.numeric.int.type";
  static final String RANGE = "sil.error.usr.field.range";
  static final String DUPLICATES = "sil.error.usr.field.duplicateEntries";
  static final String DATE_FORMAT = "sil.error.usr.date.format";
  static final String DATE_ERROR = "results.web.error.usr.regime.date.error";
  static final String COPY_ERROR = "results.web.error.usr.regime.copy.error";
  static final String BASE_TECH_MTHD = "results.web.usr.database.record.atvtyBaseTechMthd";
  static final String BASE_OBJ = "results.web.usr.database.record.BaseObj";
  static final String OVERRIDE_LABEL = "Override Activation Date";
  static final String MIN_DATE = "1900-01-01";

  /** TD1 ("Activity must have unique entries.") is never applied: ArrayList.contains on a clone (R15, Keep off). */
  static final boolean LEGACY_DUPLICATE_ACTIVITY_CHECK = false;

  private Trt531Rules() {}

  /** The activity values as posted (trimmed, as the legacy bean setters did). */
  record ActivityForm(String offset, String base, String technique, String method, String objective1,
      String objective2, String objective3) {
    static ActivityForm of(Trt531Requests.ActivitySave r) {
      return new ActivityForm(t(r.activityStartOffsetYears()), t(r.silvBaseCode()), t(r.silvTechniqueCode()),
          t(r.silvMethodCode()), t(r.silvObjectiveCode1()), t(r.silvObjectiveCode2()), t(r.silvObjectiveCode3()));
    }
  }

  /** The code lists of the expired-code validators (R531F:98-127). */
  record CodeLists(List<CodeEntry> base, List<CodeEntry> technique, List<CodeEntry> method,
      List<CodeEntry> objective) {}

  /**
   * Save (TRDVM:80-91): the Offset chain (TD2), Base required (TD3), objectives unique (TD4, case-insensitive,
   * blanks ignored), then the expired-code validators (TD5) for base, technique, method and objectives 1-3, each
   * exempting the value the row was loaded with ({@code exempt}, empty for a new activity).
   */
  static void saveRules(Violations v, ActivityForm f, CodeLists codes, Map<String, Object> exempt, LocalDate today) {
    v.add(offsetChain(f.offset()));
    v.add(LegacyValidators.required("silvBaseCode", f.base(), "Base"));
    v.add(objectivesUnique(f.objective1(), f.objective2(), f.objective3()));
    v.add(LegacyValidators.codeExpiry("silvBaseCode", f.base(), "Activity Base Codes", ex(exempt, "SILV_BASE_CODE"),
        codes.base(), today));
    v.add(LegacyValidators.codeExpiry("silvTechniqueCode", f.technique(), "Technique Codes",
        ex(exempt, "SILV_TECHNIQUE_CODE"), codes.technique(), today));
    v.add(LegacyValidators.codeExpiry("silvMethodCode", f.method(), "Method Codes", ex(exempt, "SILV_METHOD_CODE"),
        codes.method(), today));
    v.add(LegacyValidators.codeExpiry("silvObjectiveCode1", f.objective1(), "Objective Codes 1",
        ex(exempt, "SILV_OBJECTIVE_CODE_1"), codes.objective(), today));
    v.add(LegacyValidators.codeExpiry("silvObjectiveCode2", f.objective2(), "Objective Codes 2",
        ex(exempt, "SILV_OBJECTIVE_CODE_2"), codes.objective(), today));
    v.add(LegacyValidators.codeExpiry("silvObjectiveCode3", f.objective3(), "Objective Codes 3",
        ex(exempt, "SILV_OBJECTIVE_CODE_3"), codes.objective(), today));
  }

  /**
   * TD2: {@code IntegerFieldValidator("Offset", not required)} then {@code IntegerLimitsValidator(-9, 99,
   * required)}; the chain stops at the first failure.
   */
  static RuleViolation offsetChain(String offset) {
    if (offset != null && !offset.trim().isEmpty()) {
      try {
        Integer.valueOf(offset);
      } catch (NumberFormatException e) {
        return RuleViolation.fieldError("activityStartOffsetYears", INT_TYPE, "Offset");
      }
    }
    if (offset == null || offset.trim().isEmpty()) {
      return RuleViolation.fieldError("activityStartOffsetYears", REQUIRED, "Offset");
    }
    return LegacyValidators.integerLimits("activityStartOffsetYears", offset, "Offset", -9, 99);
  }

  /** TD4 {@code NoDuplicatesFieldValidator} over objectives 1-3: "Objective Codes must have unique entries.". */
  static RuleViolation objectivesUnique(String... values) {
    for (int i = 0; i < values.length; i++) {
      if (values[i] == null || values[i].isEmpty()) continue;
      for (int j = i + 1; j < values.length; j++) {
        if (values[j] != null && !values[j].isEmpty() && values[i].equalsIgnoreCase(values[j])) {
          return RuleViolation.fieldError("silvObjectiveCode1", DUPLICATES, "Objective Codes");
        }
      }
    }
    return null;
  }

  /**
   * {@code RESULTS_TREAT_REGIME_ACTIVITY.validate}: mandatories (regime, base, offset), the base/technique/method
   * combination ({@code RESULTS_GET_ACT_XREF_ID} IS NULL), then each non-null objective against the base
   * ({@code RESULTS_GET_BASE_OBJ_COUNT} = 0), one error per failing objective.
   */
  static void packageRules(Violations v, Long regimeId, ActivityForm f,
      BiFunction<String, String[], Boolean> xrefExists, Predicate<String> objectiveValidForBase) {
    if (regimeId == null) v.add(RuleViolation.error(REQUIRED, "Treatment Regime"));
    if (f.base().isEmpty()) v.add(RuleViolation.error(REQUIRED, "Base"));
    if (f.offset().isEmpty()) v.add(RuleViolation.error(REQUIRED, "Offset"));
    if (!xrefExists.apply(n(f.base()), new String[] {n(f.technique()), n(f.method())})) {
      v.add(RuleViolation.error(BASE_TECH_MTHD));
    }
    for (String o : new String[] {f.objective1(), f.objective2(), f.objective3()}) {
      if (!o.isEmpty() && !f.base().isEmpty() && !objectiveValidForBase.test(o)) {
        v.add(RuleViolation.error(BASE_OBJ));
      }
    }
  }

  /**
   * Recalculate (action {@code Date}, TRDVM:84) chain: TD6 any shown activity without a planned date while the
   * override is blank, then TD7 the date format, then TD8 the range [1900-01-01, today].
   */
  static RuleViolation recalculateChain(boolean anyShownPlannedDateBlank, String override, LocalDate today) {
    String o = t(override);
    if (anyShownPlannedDateBlank && o.isEmpty()) {
      return RuleViolation.fieldError("overrideActivationDate", DATE_ERROR, OVERRIDE_LABEL);
    }
    return formatAndRange(o, today);
  }

  /**
   * Copy (TRDVM:85) chain: TD9 the override differs from the date the planned dates were last recalculated with
   * ({@code OverrideActivationDateConsistencyValidator}, R531F:142-158), then TD7 and TD8.
   */
  static RuleViolation copyChain(String override, String lastRecalculated, LocalDate today) {
    String o = t(override);
    if (!o.equals(t(lastRecalculated))) return RuleViolation.fieldError("overrideActivationDate", COPY_ERROR);
    return formatAndRange(o, today);
  }

  /** TD7 {@code DateValidator(.., "YYYY-MM-DD", "yyyy-MM-dd", false)} then TD8 {@code DateRangeValidator}. */
  static RuleViolation formatAndRange(String o, LocalDate today) {
    RuleViolation format = LegacyValidators.date("overrideActivationDate", o, DATE_FORMAT, OVERRIDE_LABEL,
        "YYYY-MM-DD", false);
    if (format != null || o.isEmpty()) return format;
    String max = today.toString();
    if (o.compareTo(MIN_DATE) < 0 || max.compareTo(o) < 0) {
      return RuleViolation.fieldError("overrideActivationDate", RANGE, OVERRIDE_LABEL, MIN_DATE, max);
    }
    return null;
  }

  private static String ex(Map<String, Object> row, String col) {
    if (row == null) return null;
    Object v = row.get(col);
    return v == null ? "" : v.toString().trim();
  }

  static String t(String s) {
    return s == null ? "" : s.trim();
  }

  static String n(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
