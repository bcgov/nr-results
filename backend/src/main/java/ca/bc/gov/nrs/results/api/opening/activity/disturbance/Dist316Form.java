package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * The Java side of RESULTS316 Save ({@code Results316DisturbRsltsForm}, legacy nr-results
 * {@code web/form/Results316DisturbRsltsForm.java}): the bean setters' trim, {@code forceFormats("Save")} (upper-case
 * licence / cutting permit / cut block), then the "Save" validators in registration order (initValidators); each
 * validator reports at most one error and all of them run (legacy FormValidator). Form validation ran before the
 * action (Struts {@code validate}), so before the key-changed test and the package call
 * (docs/legacy/business-rules-java.md "Disturbance (316)").
 */
public final class Dist316Form {

  static final String START = "Disturbance Start Date";
  static final String END = "Disturbance End Date";
  static final String AREA = "Disturbance Area";
  static final String CODE = "Disturbance Code";
  static final String LESS_EQUAL = "sil.error.usr.field.lessthanequal";
  static final String GREATER = "sil.error.usr.field.greaterthan";
  static final String DECIMALS = "results.web.error.user.decimal_places";
  static final String SYSTEM_REQUIRED = "results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeRequired";
  static final String SYSTEM_NOT_REQUIRED =
      "results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeNotRequired";
  static final String END_DATE_MANDATORY = "results.web.error.distEndDateMandCompleteInd";

  private Dist316Form() {}

  /** The Save fields after the bean setters (trim, NULL as "") and {@code forceFormats}. */
  public record Values(String activityLicenseeId, String silvTechniqueCode, String silvSystemCode,
      String silvSystemVariantCode, String silvCutPhaseCode, String disturbanceStartDate, String atuCompletionDate,
      String treatmentAmount, String drForestFileId, String drCuttingPermitId, String drCutBlockId,
      String disturbanceCode, String disturbanceCompletedInd) {}

  /** The values the form was loaded with: the {@code CodeExpiryValidator} exemptions ({@code setBean}). */
  public record Loaded(String silvTechniqueCode, String silvSystemCode, String silvSystemVariantCode,
      String silvCutPhaseCode, String disturbanceCode) {

    public static final Loaded NONE = new Loaded("", "", "", "", "");
  }

  /** Bean setters ({@code value.trim()}, NULL kept as ""), {@code reset} (checkbox N), {@code forceFormats("Save")}. */
  public static Values of(Dist316SaveRequest r, String technique) {
    return new Values(t(r.activityLicenseeId()), t(technique), t(r.silvSystemCode()), t(r.silvSystemVariantCode()),
        t(r.silvCutPhaseCode()), t(r.disturbanceStartDate()), t(r.atuCompletionDate()), t(r.treatmentAmount()),
        upper(r.drForestFileId()), upper(r.drCuttingPermitId()), upper(r.drCutBlockId()), t(r.disturbanceCode()),
        "Y".equalsIgnoreCase(t(r.disturbanceCompletedInd())) ? "Y" : "N");
  }

  /** The "Save" validators (form lines ~372-394), in registration order. */
  public static Violations validate(Values v, Loaded loaded, Function<String, List<CodeEntry>> codes,
      LocalDate today) {
    Violations out = new Violations();
    out.add(LegacyValidators.date("disturbanceStartDate", v.disturbanceStartDate(), "sil.error.usr.date.format",
        START, "YYYY-MM-DD", false));
    out.add(LegacyValidators.date("atuCompletionDate", v.atuCompletionDate(), "sil.error.usr.date.format", END,
        "YYYY-MM-DD", false));
    out.add(LegacyValidators.required("disturbanceStartDate", v.disturbanceStartDate(), START));
    out.add(LegacyValidators.required("treatmentAmount", v.treatmentAmount(), AREA));
    out.add(LegacyValidators.required("disturbanceCode", v.disturbanceCode(), CODE));
    out.add(startNotAfterEnd(v));
    out.add(LegacyValidators.yearInRange("disturbanceStartDate", v.disturbanceStartDate(), START));
    out.add(LegacyValidators.yearInRange("atuCompletionDate", v.atuCompletionDate(), END));
    out.add(LegacyValidators.decimalPlaces("treatmentAmount", v.treatmentAmount(), AREA, DECIMALS, 1));
    out.add(LegacyValidators.floatField("treatmentAmount", v.treatmentAmount(), AREA, false));
    out.add(notAfterToday("disturbanceStartDate", v.disturbanceStartDate(), START, today));
    out.add(notAfterToday("atuCompletionDate", v.atuCompletionDate(), END, today));
    out.add(areaAtMost(v.treatmentAmount()));
    out.add(areaGreaterThanZero(v.treatmentAmount()));
    out.add(LegacyValidators.codeExpiry("silvTechniqueCode", v.silvTechniqueCode(), "Technique Codes",
        loaded.silvTechniqueCode(), codes.apply("results.lookup.dnTechniqueCodes"), today));
    out.add(LegacyValidators.codeExpiry("silvSystemCode", v.silvSystemCode(), "System Codes",
        loaded.silvSystemCode(), codes.apply("results.lookup.silvSystemCodes"), today));
    out.add(LegacyValidators.codeExpiry("silvSystemVariantCode", v.silvSystemVariantCode(), "Variant Codes",
        loaded.silvSystemVariantCode(), codes.apply("results.lookup.silvSysVarCodes"), today));
    out.add(LegacyValidators.codeExpiry("silvCutPhaseCode", v.silvCutPhaseCode(), "Phase Codes",
        loaded.silvCutPhaseCode(), codes.apply("results.lookup.silvCutPhaseCodes"), today));
    out.add(LegacyValidators.codeExpiry("disturbanceCode", v.disturbanceCode(), "Disturbance Codes",
        loaded.disturbanceCode(), codes.apply("results.lookup.disturbanceCodes"), today));
    out.add(codeSystem(v.disturbanceCode(), v.silvSystemCode()));
    out.add(endDateWhenCompleted(v.disturbanceCompletedInd(), v.atuCompletionDate()));
    return out;
  }

  /**
   * {@code distStartDateCompare}: both non-blank and start {@code compareTo} end &gt; 0 (a <b>string</b>
   * comparison, register R13: identical to a date comparison for valid YYYY-MM-DD values).
   */
  static RuleViolation startNotAfterEnd(Values v) {
    String s = v.disturbanceStartDate();
    String e = v.atuCompletionDate();
    if (s.isEmpty() || e.isEmpty() || s.compareTo(e) <= 0) return null;
    return RuleViolation.fieldError("disturbanceStartDate", LESS_EQUAL, START, END);
  }

  /**
   * {@code disturbStartDateLessThanCurrentDate} / {@code disturbEndDateLessThanCurrentDate}
   * ({@code DateLessThanGreaterThanValidator(..., "<=")}): a parsable date after today; an unparsable one passes.
   */
  static RuleViolation notAfterToday(String field, String value, String label, LocalDate today) {
    if (value == null || value.isEmpty()) return null;
    LocalDate d = LegacyValidators.parse(value);
    if (d == null || !d.isAfter(today)) return null;
    return RuleViolation.fieldError(field, LESS_EQUAL, label, "Today's Date");
  }

  /** {@code distAreaLessThan}: {@code Double.parseDouble(area) > 999999999.9}; unparsable passes. */
  static RuleViolation areaAtMost(String area) {
    if (area == null || area.isEmpty()) return null;
    try {
      if (Double.parseDouble(area) > 999999999.9) {
        return RuleViolation.fieldError("treatmentAmount", LESS_EQUAL, AREA, "999999999.9");
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /** {@code GreaterThanValidator(.., "Disturbance Area", 0, false)}: trimmed, not {@code > 0}; unparsable passes. */
  static RuleViolation areaGreaterThanZero(String area) {
    String a = area == null ? "" : area.trim();
    if (a.isEmpty()) return null;
    try {
      if (!(Double.parseDouble(a) > 0)) return RuleViolation.fieldError("treatmentAmount", GREATER, AREA, "0");
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /**
   * {@code disturbCodeSystemDataValidator}: code L or S needs a system; any other code (blank included) needs the
   * system blank.
   */
  static RuleViolation codeSystem(String code, String system) {
    boolean loggedOrSalvage = "L".equals(code) || "S".equals(code);
    boolean blank = system == null || system.isBlank();
    if (loggedOrSalvage && blank) return RuleViolation.fieldError("silvSystemCode", SYSTEM_REQUIRED);
    if (!loggedOrSalvage && !blank) return RuleViolation.fieldError("silvSystemCode", SYSTEM_NOT_REQUIRED);
    return null;
  }

  /** {@code disturbEndDateExistsWhenCompletedInd}. */
  static RuleViolation endDateWhenCompleted(String completedInd, String endDate) {
    if ("Y".equalsIgnoreCase(completedInd) && (endDate == null || endDate.isBlank())) {
      return RuleViolation.fieldError("atuCompletionDate", END_DATE_MANDATORY);
    }
    return null;
  }

  static String t(String s) {
    return s == null ? "" : s.trim();
  }

  static String upper(String s) {
    return t(s).toUpperCase(Locale.ROOT);
  }
}
