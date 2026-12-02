package ca.bc.gov.nrs.results.api.opening.tombstone;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The tombstone area texts exactly as {@code RESULTS_TOMBSTONE.GET} produced
 * them: the value was first stored in a {@code RESULTS_TOMBSTONE_TEMP} column
 * (which rounds to the column scale), then read back with {@code TO_CHAR}.
 *
 * <ul>
 *   <li>Exhibit A and disturbance area: {@code NUMBER(11,4)}, then
 *       {@code TO_CHAR(x,'fm9999990.0999')}: at least one integer digit, one to
 *       four decimals (trailing zeros after the first decimal dropped).</li>
 *   <li>NAR and forest cover area: {@code NUMBER(12,1)}, then
 *       {@code TO_CHAR(x,'fm99999999990.0')}: exactly one decimal.</li>
 * </ul>
 * NULL stays NULL ({@code ""}).
 */
public final class AreaFormat {

  private AreaFormat() {}

  /** Exhibit A (planned gross block) and disturbance gross area. */
  public static String fourDecimals(BigDecimal v) {
    return format(v, 7, 4, 1);
  }

  /** NAR and forest cover area. */
  public static String oneDecimal(BigDecimal v) {
    return format(v, 11, 1, 1);
  }

  /**
   * Store in {@code NUMBER(intDigits+scale, scale)} (round half away from
   * zero), then {@code TO_CHAR} with an FM mask of {@code intDigits} integer
   * positions (the last one '0') and {@code scale} decimals of which the first
   * {@code minDecimals} are '0'.
   */
  static String format(BigDecimal v, int intDigits, int scale, int minDecimals) {
    if (v == null) return "";
    BigDecimal stored = v.setScale(scale, RoundingMode.HALF_UP);
    BigDecimal abs = stored.abs();
    String intPart = abs.toBigInteger().toString();
    if (intPart.length() > intDigits) {
      // The temp-table insert would have failed (ORA-01438) before TO_CHAR ran.
      throw new IllegalStateException("Area " + v + " exceeds NUMBER(" + (intDigits + scale) + "," + scale + ")");
    }
    String frac = abs.toPlainString();
    int dot = frac.indexOf('.');
    frac = dot < 0 ? "" : frac.substring(dot + 1);
    while (frac.length() > minDecimals && frac.endsWith("0")) {
      frac = frac.substring(0, frac.length() - 1);
    }
    while (frac.length() < minDecimals) frac = frac + "0";
    return (stored.signum() < 0 ? "-" : "") + intPart + "." + frac;
  }
}
