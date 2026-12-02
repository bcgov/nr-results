package ca.bc.gov.nrs.results.api.validation;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.Set;

/**
 * The four-part opening number (mapsheet grid+letter, square, quad.subquad,
 * number): legacy {@code sil/common/business/Opening} formatting and
 * {@code sil/common/validators/OpeningValidator}, ported line for line.
 */
public final class OpeningNumber {

  private OpeningNumber() {}

  /** Formatted parts, as {@code forceFormats()} left them on the bean. */
  public record Parts(String p1, String p2, String p3, String p4) {

    public boolean isBlank() {
      return isEmpty(p1) && isEmpty(p2) && isEmpty(p3) && isEmpty(p4);
    }
  }

  /** {@code forceFormats}: all four parts as legacy formatted them before searching or saving. */
  public static Parts format(String p1, String p2, String p3, String p4) {
    String f1 = field1(nz(p1));
    String f2 = field2(nz(p2));
    String f3 = field3(nz(p1), nz(p2), nz(p3), nz(p4));
    String f4 = field4(nz(p4));
    return new Parts(f1, f2, f3, f4);
  }

  /** Upper case, left-padded with spaces to 4. Blank stays as given. */
  static String field1(String s) {
    return s.trim().isEmpty() ? s : padLeft(s.toUpperCase(), 4, ' ');
  }

  /** Upper case, left-padded with '0' to 3. */
  static String field2(String s) {
    return s.trim().isEmpty() ? s : padLeft(s.toUpperCase(), 3, '0');
  }

  /** "0.0" when part 3 is blank but parts 1, 2 and 4 are filled. */
  static String field3(String f1, String f2, String f3, String f4) {
    if (f3.trim().isEmpty() && !f1.trim().isEmpty() && !f2.trim().isEmpty() && !f4.trim().isEmpty()) {
      return "0.0";
    }
    return f3;
  }

  /**
   * Trimmed; "0000" becomes blank; leading zeros and spaces become spaces;
   * upper case, left-padded with spaces to 4.
   */
  static String field4(String s) {
    String r = s.trim();
    if (r.equals("0000")) r = "";
    StringBuilder tmp = new StringBuilder();
    for (int i = 0; i < r.length(); i++) {
      char c = r.charAt(i);
      if (c == ' ' || c == '0') {
        tmp.append(' ');
      } else {
        tmp.append(r.substring(i));
        break;
      }
    }
    String out = tmp.toString();
    return out.trim().isEmpty() ? out : padLeft(out.toUpperCase(), 4, ' ');
  }

  /** TextFormatter.pad: prepend until length n; never truncates. */
  public static String padLeft(String s, int n, char c) {
    StringBuilder b = new StringBuilder(s);
    while (b.length() < n) b.insert(0, c);
    return b.toString();
  }

  private static final Set<String> GRIDS = Set.of(
      "82", "83", "92", "93", "94", " 82", " 83", " 92", " 93", " 94",
      "082", "083", "092", "093", "094", "102", "103", "104", "105", "114");

  private static final Set<String> NTG_SQUARES = Set.of(
      "00", "01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16");

  /**
   * OpeningValidator with partialInd / requiredInd as the caller passes them.
   * Returns the first error, or null. {@code label} is the field label (e.g.
   * "Opening").
   */
  public static RuleViolation validate(String raw1, String raw2, String raw3, String raw4, String label,
      boolean partialInd, boolean requiredInd) {
    String s1 = nz(raw1);
    String s2 = nz(raw2);
    String s3 = nz(raw3);
    String s4 = nz(raw4);
    if (!requiredInd && s1.isEmpty() && s2.isEmpty() && s3.isEmpty() && s4.isEmpty()) return null;

    RuleViolation partial = RuleViolation.fieldError("openingNumber", "sil.error.usr.opening.partial.entry", label);
    if (has(s2) && !has(s1)) return partial;
    if (has(s3) && (!has(s1) || !has(s2))) return partial;
    if (has(s4) && (!has(s1) || !has(s2) || !has(s3))) return partial;

    String o1 = field1(s1);
    String o2 = field2(s2);
    String o3 = field3(o1, o2, s3, s4);
    String o4 = field4(s4);

    String c1 = o1 + "   ";
    String c3 = o3 + "   ";
    String grid;
    String letter;
    if (c1.length() == 3) {           // unreachable after concat; kept as legacy wrote it
      grid = c1.substring(0, 2);
      letter = c1.substring(2, 3);
    } else {
      grid = c1.substring(0, 3);
      letter = c1.substring(3, 4);
    }
    String quad = c3.substring(0, 1);
    String decimal = c3.substring(1, 2);
    String subQuad = c3.substring(2, 3);

    if (requiredInd && (c1.isEmpty() || o2.isEmpty())) {
      return RuleViolation.fieldError("openingNumber", "sil.error.usr.required", label);
    }
    if (partialInd) {
      if (c1.isEmpty() && !(o2.isEmpty() && c3.isEmpty() && o4.isEmpty())) return partial;
    } else if ((has(o1) || has(o2) || has(o3) || has(o4)) && (!has(o1) || !has(o2) || !has(o3) || !has(o4))) {
      return RuleViolation.fieldError("openingNumber", "sil.web.error.usr.opening.partial.notAllowed");
    }

    if (!GRIDS.contains(grid)) return invalid("Mapsheet Grid");
    if (letter.length() != 1 || !("ABCDEFGHIJKLMNOP".contains(letter) || letter.equals("W"))) {
      return invalid("Mapsheet Letter");
    }

    if (!(partialInd && o2.isEmpty()) && !o2.isEmpty()) {
      char a = o2.charAt(0);
      if ("ABCDEFGHW".indexOf(a) >= 0) {
        // Legacy compares the whole part (which starts with a letter) with
        // "00".."16", so this always fails: letter-prefixed squares are rejected.
        if (!NTG_SQUARES.contains(o2)) return invalid("NTG Code");
      } else {
        try {
          int f = Integer.parseInt(o2);
          if (f < 0 || f > 101) return invalid("BCGS Number");
        } catch (NumberFormatException e) {
          return RuleViolation.fieldError("openingNumber", "sil.error.usr.invalid.bcgs.format");
        }
      }
    }

    if (!(partialInd && (o3.isEmpty() || o4.isEmpty()))) {
      if (!decimal.equals(".")) return invalid("Mapsheet Quadrant");
      if ("01234".indexOf(quad) < 0 || quad.isEmpty()) return invalid("Mapsheet Quadrant");
      if ("01234".indexOf(subQuad) < 0 || subQuad.isEmpty()) return invalid("Mapsheet Subquadrant");
    }

    if (!(partialInd && o4.isEmpty())) {
      String c4 = o4 + "   ";
      for (int i = 0; i < 4; i++) {
        char ch = c4.charAt(i);
        if (!(Character.isLetterOrDigit(ch) || ch == ' ')) return invalid("Opening Number");
      }
    }
    return null;
  }

  private static RuleViolation invalid(String what) {
    return RuleViolation.fieldError("openingNumber", "sil.error.usr.invalid.value", what);
  }

  /** Legacy StringUtils.hasAValue: not null and not blank. */
  static boolean has(String s) {
    return s != null && !s.trim().isEmpty();
  }

  private static boolean isEmpty(String s) {
    return s == null || s.isEmpty();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
