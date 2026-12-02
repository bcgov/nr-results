package ca.bc.gov.nrs.results.api.validation;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;

/**
 * Legacy SIL field validators (sil/common/validators, and
 * results/common/validators/ResultsApprovalDateValidator), ported exactly. Each
 * returns the violation or null; screens collect them in legacy order
 * (FormValidator ran every validator for the action, one error each).
 */
public final class LegacyValidators {

  private static final DateTimeFormatter STRICT_DATE =
      DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

  private LegacyValidators() {}

  /**
   * DateValidator for "yyyy-MM-dd": length 10 with dashes, year 1..9999,
   * month 1..12, then a strict parse that must round-trip (else invalid day).
   */
  public static RuleViolation date(String field, String value, String msgKey, String label, String labelFormat,
      boolean required) {
    if (value == null || value.isEmpty()) {
      return required ? RuleViolation.fieldError(field, "sil.error.usr.required", label) : null;
    }
    String v = value.trim();
    RuleViolation format = RuleViolation.fieldError(field, msgKey, label, labelFormat);
    if (v.length() != 10 || v.charAt(4) != '-' || v.charAt(7) != '-') return format;
    try {
      int y = Integer.parseInt(v.substring(0, 4));
      if (y < 1 || y > 9999) return RuleViolation.fieldError(field, "sil.error.usr.date.invalid.year", label);
    } catch (NumberFormatException e) {
      return RuleViolation.fieldError(field, "sil.error.usr.date.invalid.year", label);
    }
    try {
      int m = Integer.parseInt(v.substring(5, 7));
      if (m < 1 || m > 12) return RuleViolation.fieldError(field, "sil.error.usr.date.invalid.month", label);
    } catch (NumberFormatException e) {
      return RuleViolation.fieldError(field, "sil.error.usr.date.invalid.month", label);
    }
    try {
      if (!LocalDate.parse(v, STRICT_DATE).format(STRICT_DATE).equals(v)) {
        return RuleViolation.fieldError(field, "sil.error.usr.date.invalid.day", label);
      }
    } catch (DateTimeParseException e) {
      return RuleViolation.fieldError(field, "sil.error.usr.date.invalid.day", label);
    }
    return null;
  }

  /**
   * DateRangeCompareValidator, not required, operator "&lt;=": only when both
   * dates are present and parse; error carries (label1, label2, "&lt;=").
   */
  public static RuleViolation dateLessOrEqual(String field, String from, String to, String msgKey, String label1,
      String label2) {
    if (from == null || from.isEmpty() || to == null || to.isEmpty()) return null;
    LocalDate d1 = parse(from);
    LocalDate d2 = parse(to);
    if (d1 == null || d2 == null) return null;
    return d1.isAfter(d2) ? RuleViolation.fieldError(field, msgKey, label1, label2, "<=") : null;
  }

  /** IntegerFieldValidator: blank OK unless required; Long when allowLongs. */
  public static RuleViolation integer(String field, String value, String label, boolean required, boolean allowLongs) {
    if (value == null || value.trim().isEmpty()) {
      return required ? RuleViolation.fieldError(field, "sil.error.usr.required.field", label) : null;
    }
    try {
      if (allowLongs) Long.valueOf(value);
      else Integer.valueOf(value);
    } catch (NumberFormatException e) {
      return RuleViolation.fieldError(field, "sil.error.usr.numeric.int.type", label);
    }
    return null;
  }

  /** The 1900–2050 year check legacy search forms applied to date criteria of length 10. */
  public static RuleViolation yearInRange(String field, String value, String label) {
    if (value == null || value.isEmpty() || value.length() != 10) return null;
    try {
      int year = Integer.parseInt(value.substring(0, 4));
      if (year < 1900 || year > 2050) {
        return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, "1900", "2050");
      }
    } catch (NumberFormatException e) {
      // caught by the date validator
    }
    return null;
  }

  /** {@code RequiredFieldValidator}: null or "" (not trimmed) is "{0} is mandatory.". */
  public static RuleViolation required(String field, String value, String label) {
    return value == null || value.isEmpty() ? RuleViolation.fieldError(field, "sil.error.usr.required", label) : null;
  }

  /**
   * {@code FloatFieldValidator}: blank (trimmed) is mandatory or OK; {@code Float.valueOf}
   * must parse, and a leading "+" (length &gt; 1) is refused.
   */
  public static RuleViolation floatField(String field, String value, String label, boolean required) {
    if (value == null || value.trim().isEmpty()) {
      return required ? RuleViolation.fieldError(field, "sil.error.usr.required", label) : null;
    }
    RuleViolation error = RuleViolation.fieldError(field, "sil.error.usr.numeric.float.type", label);
    try {
      Float.valueOf(value);
      if (value.length() > 1 && value.startsWith("+")) return error;
    } catch (NumberFormatException e) {
      return error;
    }
    return null;
  }

  /**
   * {@code FloatRangeValidator} (negativeOk=false): blank is mandatory or OK; any "-" is
   * "Negative floats are not allowed for {0}."; an unparsable value passes (the float
   * validator reports it); out of [min,max] is "{0} field must be in the range [{1},{2}].".
   */
  public static RuleViolation floatRange(String field, String value, String label, double min, double max,
      boolean required) {
    if (value == null || value.trim().isEmpty()) {
      return required ? RuleViolation.fieldError(field, "sil.error.usr.required", label) : null;
    }
    if (value.contains("-")) return RuleViolation.fieldError(field, "sil.error.usr.float.negative", label);
    try {
      double f = Double.parseDouble(value);
      if ((f - min) < 0.0 || (f - max) > 0.0) {
        return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, Double.toString(min),
            Double.toString(max));
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /** {@code DecimalPlacesValidator} with decimalsRequired=false: more than {@code n} decimals is an error. */
  public static RuleViolation decimalPlaces(String field, String value, String label, String msgKey, int n) {
    if (value == null || value.isEmpty()) return null;
    try {
      Double.parseDouble(value);
    } catch (RuntimeException e) {
      return null;
    }
    int pos = value.indexOf('.');
    if (pos < 0) return null;
    return value.substring(pos).length() - 1 > n ? RuleViolation.fieldError(field, msgKey, label, Integer.toString(n))
        : null;
  }

  /**
   * {@code ResultsApprovalDateValidator(form, field, "Approval Date", "yyyy-MM-dd", required)}:
   * the DateValidator checks ("{0} must be in the format YYYY-MM-DD.", year, month, day),
   * then (label "Approval Date") after today is
   * {@code results.error.usr.approval.date.late}, before 1900-01-01 is
   * {@code results.error.usr.approval.date.early}.
   */
  public static RuleViolation approvalDate(String field, String value, String label, boolean required,
      LocalDate today) {
    RuleViolation basic = date(field, value, "sil.error.usr.date.format", label, "YYYY-MM-DD",
        required);
    if (basic != null || value == null || value.isEmpty()) return basic;
    LocalDate d = parse(value.trim().substring(0, 10));
    if (d == null) return RuleViolation.fieldError(field, "sil.error.usr.date.format", label, "YYYY-MM-DD");
    if ("Approval Date".equalsIgnoreCase(label)) {
      // cal.getTime().before(approvalDate): the approval date's midnight is after "now", i.e. a future day.
      if (d.isAfter(today)) return RuleViolation.fieldError(field, "results.error.usr.approval.date.late", label);
      if (d.isBefore(LocalDate.of(1900, 1, 1))) {
        return RuleViolation.fieldError(field, "results.error.usr.approval.date.early", label);
      }
    }
    return null;
  }

  /**
   * {@code CodeExpiryValidator}: a value equal to the one the form was loaded with
   * ({@code exempt}) passes; otherwise a value that is an expired code of the list
   * ({@code !ExtCodeBean.isValid()}) is "{0} is an expired code, please pick a non-expired code.".
   */
  public static RuleViolation codeExpiry(String field, String value, String label, String exempt,
      List<CodeEntry> codes, LocalDate today) {
    String current = value == null ? "" : value;
    if (current.equals(exempt == null ? "" : exempt)) return null;
    for (CodeEntry c : codes) {
      if (!isValid(c, today) && current.equals(c.code())) {
        return RuleViolation.fieldError(field, "sil.web.error.usr.code-expired", label, current);
      }
    }
    return null;
  }

  /**
   * {@code ExtCodeBean.isValid()}: {@code now.after(effective) && now.before(expiry)} with
   * midnight dates, i.e. valid from the effective day up to, not including, the expiry day.
   */
  public static boolean isValid(CodeEntry c, LocalDate today) {
    String t = today.toString();
    boolean afterEffective = c.effectiveDate() == null || c.effectiveDate().isEmpty()
        || c.effectiveDate().compareTo(t) <= 0;
    boolean beforeExpiry = c.expiryDate() == null || c.expiryDate().isEmpty() || c.expiryDate().compareTo(t) > 0;
    return afterEffective && beforeExpiry;
  }

  /** {@code AlphaNumericValidator} (not required): every trimmed char is a letter or digit; null passes. */
  public static RuleViolation alphaNumeric(String field, String value, String label) {
    String s = value == null ? "" : value.trim();
    for (int i = 0; i < s.length(); i++) {
      if (!Character.isLetterOrDigit(s.charAt(i))) {
        return RuleViolation.fieldError(field, "sil.error.usr.field.notAlphaNumeric", label);
      }
    }
    return null;
  }

  /**
   * {@code IntegerLimitsValidator} (not required): blank (trimmed) or unparsable passes;
   * {@code Long.parseLong} outside [min,max] is "{0} field must be in the range [{1},{2}].".
   */
  public static RuleViolation integerLimits(String field, String value, String label, long min, long max) {
    if (value == null || value.trim().isEmpty()) return null;
    try {
      long n = Long.parseLong(value);
      if (n < min || n > max) {
        return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, Long.toString(min),
            Long.toString(max));
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /**
   * {@code GreaterThanLessThanValidator(from, to, equalAllowed=true, required=false, toLabel, fromLabel,
   * requireBothFields=false)}: with both values (trimmed), to &lt; from is
   * "{0} must be greater than or equal to {1}."; anything unparsable passes.
   */
  public static RuleViolation greaterOrEqual(String field, String from, String to, String toLabel,
      String fromLabel) {
    String f = from == null ? "" : from.trim();
    String t = to == null ? "" : to.trim();
    if (f.isEmpty() || t.isEmpty()) return null;
    try {
      if (Double.parseDouble(t) - Double.parseDouble(f) < 0.0) {
        return RuleViolation.fieldError(field, "sil.error.usr.field.greaterthanOrEqual", toLabel, fromLabel);
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /**
   * {@code ANDFieldValidator(labels, msg, required=false)}: all empty or all filled (not trimmed;
   * null counts as empty) passes; otherwise {@code msgKey} (or {@code sil.error.usr.required.field.multi}
   * with more than two fields) with the labels joined as legacy createError did ("A, and B").
   */
  public static RuleViolation andFields(String field, List<String> values, List<String> labels, String msgKey) {
    long empty = values.stream().filter(v -> v == null || v.isEmpty()).count();
    if (empty == 0 || empty == values.size()) return null;
    StringBuilder b = new StringBuilder(labels.get(0));
    for (int i = 1; i < labels.size() - 1; i++) b.append(", ").append(labels.get(i));
    b.append(", and ").append(labels.get(labels.size() - 1));
    String key = values.size() > 2 ? "sil.error.usr.required.field.multi" : msgKey;
    return RuleViolation.fieldError(field, key, b.toString());
  }

  /** SimpleDateFormat("yyyy-MM-dd") non-lenient parse, or null. */
  public static LocalDate parse(String v) {
    try {
      return LocalDate.parse(v.trim(), STRICT_DATE);
    } catch (RuntimeException e) {
      return null;
    }
  }
}
