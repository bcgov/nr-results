package ca.bc.gov.nrs.results.api.audit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Oracle's text conversions as the legacy audit triggers applied them, so the
 * OLD_VALUE / NEW_VALUE strings written by Java are byte-identical to legacy.
 */
public final class OracleText {

  /** RESULTS_AUDIT_DETAIL.OLD_VALUE / NEW_VALUE are VARCHAR2(250). */
  public static final int AUDIT_VALUE_MAX = 250;

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CANADA);
  private static final DateTimeFormatter DAY_TIME_12H =
      DateTimeFormatter.ofPattern("yyyy-MM-dd hh:mm:ss a", Locale.US);

  private OracleText() {}

  /**
   * Implicit {@code TO_CHAR(number)}: no trailing zeros, no exponent for
   * ordinary magnitudes, and no leading zero before the decimal point
   * ({@code 0.5 -> ".5"}, {@code -0.5 -> "-.5"}).
   */
  public static String number(BigDecimal n) {
    if (n == null) return null;
    if (n.signum() == 0) return "0";
    String s = n.stripTrailingZeros().toPlainString();
    if (s.startsWith("0.")) return s.substring(1);
    if (s.startsWith("-0.")) return "-" + s.substring(2);
    return s;
  }

  /**
   * {@code SIL_DATE_CONVERSION.CONVERT_TO_CHAR_TRUNC_TIME}: {@code YYYY-MM-DD}
   * at midnight, otherwise {@code YYYY-MM-DD HH:MI:SS AM} (12-hour clock).
   */
  public static String dateTruncTime(LocalDateTime d) {
    if (d == null) return null;
    return d.toLocalTime().equals(LocalTime.MIDNIGHT) ? d.format(DAY) : d.format(DAY_TIME_12H);
  }

  /** {@code CONVERT_TO_CHAR(d, NULL)}: {@code YYYY-MM-DD}, used for day-granularity compares. */
  public static String day(LocalDateTime d) {
    return d == null ? null : d.format(DAY);
  }

  /** {@code TO_DATE('yyyy-mm-dd','YYYY-MM-DD')} for the triggers' date sentinels. */
  public static LocalDateTime dateLiteral(String yyyyMmDd) {
    return LocalDate.parse(yyyyMmDd).atStartOfDay();
  }

  /** RESULTS_SR_AR_IUD_TRG {@code trim_long_string}: over 250 chars -> first 244 + "[snip]". */
  public static String trimLong(String s) {
    if (s == null || s.length() <= AUDIT_VALUE_MAX) return s;
    return s.substring(0, 244) + "[snip]";
  }
}
