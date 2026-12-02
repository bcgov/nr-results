package ca.bc.gov.nrs.results.api.parity.legacy;

import java.util.Locale;

/**
 * Name matching between legacy parameters / cursor columns ({@code P_OPENING_STATUS_CODE},
 * {@code SILV_BASE_CODE}) and new JSON fields ({@code openingStatusCode}, {@code rows[].silvBaseCode}).
 */
public final class ParityNames {

  private ParityNames() {}

  /**
   * Comparison key: letters and digits only, lower case; a legacy {@code P_} prefix is dropped.
   * {@code P_OPENING_STATUS_CODE} and {@code openingStatusCode} both give {@code openingstatuscode}.
   */
  public static String key(String name) {
    if (name == null) return "";
    String n = name.strip();
    if (n.regionMatches(true, 0, "P_", 0, 2)) n = n.substring(2);
    StringBuilder b = new StringBuilder(n.length());
    for (char c : n.toCharArray()) {
      if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
    }
    return b.toString().toLowerCase(Locale.ROOT);
  }

  /** Last segment of a dotted JSON path ({@code milestones.phDeclaredInd} → {@code phDeclaredInd}). */
  public static String leaf(String path) {
    int dot = path.lastIndexOf('.');
    return dot < 0 ? path : path.substring(dot + 1);
  }
}
