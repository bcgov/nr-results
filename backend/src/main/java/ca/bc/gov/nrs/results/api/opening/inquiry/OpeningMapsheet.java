package ca.bc.gov.nrs.results.api.opening.inquiry;

import java.math.BigDecimal;

/**
 * Pure ports of small {@code RESULTS_OPENING} helpers used by 301 and 302
 * (package body {@code V9.00870__RESULTS_OPENING.sql}). Oracle string
 * semantics are kept: {@code ''} is NULL, {@code TRIM} removes spaces only,
 * {@code LPAD} truncates.
 */
public final class OpeningMapsheet {

  private OpeningMapsheet() {}

  /**
   * The six OPENING mapsheet columns from the four opening-number parts.
   * Any part may be null (Oracle left the OUT parameter NULL).
   */
  public record Parsed(String grid, String letter, String square, String quad, String subQuad, String number) {

    /** All six parts present: the only case the duplicate-opening check runs. */
    public boolean complete() {
      return grid != null && letter != null && square != null && quad != null && subQuad != null && number != null;
    }
  }

  /** {@code RESULTS_OPENING.PARSE_OPENING_MAPSHEET} (body lines 552-602). */
  public static Parsed parse(String p1, String p2, String p3, String p4) {
    String v1 = nullIfEmpty(trimSpaces(p1));
    String v2 = nullIfEmpty(trimSpaces(p2));
    String v3 = nullIfEmpty(trimSpaces(p3));
    String v4 = nullIfEmpty(ltrim(trimSpaces(p4), '0'));
    String grid = null;
    String letter = null;
    String square = null;
    String quad = null;
    String subQuad = null;
    String number = null;
    if (v1 != null) {
      v1 = quotes(lpad(v1, 4, ' '));
      grid = lpad(nullIfEmpty(ltrim(substr(v1, 1, 3), '0')), 3, ' ');
      letter = substr(v1, 4, 1);
    }
    if (v2 != null) {
      square = quotes(lpad(v2, 3, '0'));
    }
    if (v3 != null) {
      quad = substr(v3, 1, 1);
      subQuad = substr(v3, 3, 1);
    }
    if (v4 != null) {
      number = quotes(lpad(v4, 4, ' '));
      quad = quad == null ? "0" : quad;
      subQuad = subQuad == null ? "0" : subQuad;
    }
    return new Parsed(grid, letter, square, quad, subQuad, number);
  }

  /**
   * {@code RESULTS_OPENING.IS_GROSS_AREA_IN_TOLERANCE}: FALSE only when
   * {@code gross > 1000 AND gross >= planned * 1.25}; a NULL makes the comparison
   * NULL, so the area stays in tolerance.
   */
  public static boolean grossAreaInTolerance(BigDecimal gross, BigDecimal planned) {
    if (gross == null || planned == null) return true;
    return !(gross.compareTo(BigDecimal.valueOf(1000)) > 0
        && gross.compareTo(planned.multiply(new BigDecimal("1.25"))) >= 0);
  }

  /** {@code RESULTS_OPENING.OPENING_CAN_BE_UPDATED}: status in APP, AMD, SUB, AMG, FG. */
  public static boolean openingCanBeUpdated(String status) {
    return status != null && java.util.Set.of("APP", "AMD", "SUB", "AMG", "FG").contains(status);
  }

  static String trimSpaces(String s) {
    if (s == null) return null;
    int b = 0;
    int e = s.length();
    while (b < e && s.charAt(b) == ' ') b++;
    while (e > b && s.charAt(e - 1) == ' ') e--;
    return s.substring(b, e);
  }

  static String ltrim(String s, char c) {
    if (s == null) return null;
    int b = 0;
    while (b < s.length() && s.charAt(b) == c) b++;
    return s.substring(b);
  }

  /** Oracle LPAD: pads on the left to {@code n}, or truncates to the first {@code n} characters; NULL stays NULL. */
  static String lpad(String s, int n, char c) {
    if (s == null) return null;
    if (s.length() >= n) return s.substring(0, n);
    return String.valueOf(c).repeat(n - s.length()) + s;
  }

  /** Oracle SUBSTR(s, from, len) with 1-based {@code from}; an empty result is NULL. */
  static String substr(String s, int from, int len) {
    if (s == null || from > s.length()) return null;
    return nullIfEmpty(s.substring(from - 1, Math.min(s.length(), from - 1 + len)));
  }

  /** The legacy REPLACE(x, '''', '''''') quote doubling (kept: values were stored doubled). */
  private static String quotes(String s) {
    return s == null ? null : s.replace("'", "''");
  }

  static String nullIfEmpty(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
