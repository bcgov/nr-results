package ca.bc.gov.nrs.results.api.parity.legacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a legacy procedure call returned, as strings (legacy read every value with {@code getString}).
 *
 * @param outs    OUT / IN OUT scalar parameters by upper-case name; a STRUCT's attributes are added as
 *                {@code P_<ATTRIBUTE>} (the tombstone object's attributes then line up with the MAINLINE names)
 * @param cursors REF CURSOR and ARRAY results by parameter name: rows of column label → value
 */
public record LegacyResult(Map<String, String> outs, Map<String, List<Map<String, String>>> cursors) {

  public LegacyResult {
    Map<String, String> o = new LinkedHashMap<>();
    if (outs != null) outs.forEach((k, v) -> o.put(k.toUpperCase(Locale.ROOT), v));
    outs = o;
    Map<String, List<Map<String, String>>> c = new LinkedHashMap<>();
    if (cursors != null) cursors.forEach((k, v) -> c.put(k.toUpperCase(Locale.ROOT), new ArrayList<>(v)));
    cursors = c;
  }

  public String out(String name) {
    return outs.get(name.toUpperCase(Locale.ROOT));
  }

  public List<Map<String, String>> cursor(String name) {
    return cursors.getOrDefault(name.toUpperCase(Locale.ROOT), List.of());
  }

  /** {@code P_ERROR_MESSAGE}, or "" when none. */
  public String errorMessage() {
    String e = outs.get("P_ERROR_MESSAGE");
    return e == null ? "" : e.strip();
  }

  /**
   * Legacy error keys from {@code P_ERROR_MESSAGE} ({@code key:arg,arg;key2;}), arguments dropped.
   * Warnings ({@code ~W}) are kept with their marker removed.
   */
  public static List<String> errorKeys(String message) {
    List<String> keys = new ArrayList<>();
    if (message == null) return keys;
    for (String token : message.split(";")) {
      String t = token.strip();
      if (t.isEmpty()) continue;
      if (t.endsWith("~W")) t = t.substring(0, t.length() - 2);
      int colon = t.indexOf(':');
      keys.add((colon < 0 ? t : t.substring(0, colon)).strip());
    }
    return keys;
  }
}
