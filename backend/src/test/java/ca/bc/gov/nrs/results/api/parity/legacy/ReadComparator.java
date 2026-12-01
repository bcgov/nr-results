package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import ca.bc.gov.nrs.results.api.parity.legacy.ScreenMapping.ListMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compares one legacy screen read with the new service's result for the same case, field by field.
 */
public final class ReadComparator {

  private ReadComparator() {}

  /**
   * @param legacyFailure exception the legacy call threw (an unhandled NO_DATA_FOUND etc.), else null
   */
  public static List<Finding> compare(String screen, String subject, ScreenMapping mapping, LegacyResult legacy,
      Throwable legacyFailure, ModernResult modern) {
    List<Finding> out = new ArrayList<>();
    if (legacyFailure != null || legacy == null) {
      String l = legacyFailure == null ? "(no result)" : "exception: " + rootMessage(legacyFailure);
      if (modern.failed()) {
        out.add(Finding.of(screen, subject, "error", Kind.ERROR, l, modernOutcome(modern)));
      } else {
        out.add(Finding.of(screen, subject, "error", Kind.ERROR, l, "ok"));
      }
      return out;
    }
    if (modern.exception() != null) {
      out.add(Finding.of(screen, subject, "error", Kind.EXCEPTION,
          legacy.errorMessage().isEmpty() ? "ok" : legacy.errorMessage(), modern.exception()));
      return out;
    }
    boolean legacyError = !legacy.errorMessage().isEmpty() && !onlyWarnings(legacy.errorMessage());
    if (mapping.compareErrors() && (legacyError || modern.failed())) {
      Set<String> lk = new TreeSet<>(LegacyResult.errorKeys(legacy.errorMessage()));
      Set<String> mk = new TreeSet<>(modern.errorKeys());
      if (!lk.equals(mk)) {
        out.add(Finding.of(screen, subject, "error", Kind.ERROR,
            legacyError ? legacy.errorMessage() : "ok", modern.failed() ? String.join("; ", mk) : "ok"));
      }
      return out;
    }
    scalars(out, screen, subject, mapping, legacy, modern);
    lists(out, screen, subject, mapping, legacy, modern);
    return out;
  }

  private static void scalars(List<Finding> out, String screen, String subject, ScreenMapping mapping,
      LegacyResult legacy, ModernResult modern) {
    Set<String> used = new HashSet<>();
    for (Map.Entry<String, String> e : legacy.outs().entrySet()) {
      String name = e.getKey();
      if (legacy.cursors().containsKey(name) || mapping.legacyIgnored(name)) continue;
      String path = mapping.aliases().get(name);
      if (path == null) path = autoMatch(name, modern.scalars().keySet());
      if (path == null || !modern.scalars().containsKey(path)) {
        if (!ParityValues.isBlank(e.getValue()) || path != null) {
          out.add(Finding.of(screen, subject, name, Kind.UNMAPPED_LEGACY, e.getValue(),
              path == null ? "" : "(no field " + path + ")"));
        }
        continue;
      }
      used.add(path);
      String mv = modern.scalars().get(path);
      switch (ParityValues.compare(e.getValue(), mv)) {
        case EQUAL -> { }
        case FORMAT -> out.add(Finding.of(screen, subject, name + " ~ " + path, Kind.FORMAT, e.getValue(), mv));
        case DIFFERENT -> out.add(Finding.of(screen, subject, name + " ~ " + path, Kind.VALUE, e.getValue(), mv));
      }
    }
    for (Map.Entry<String, String> e : modern.scalars().entrySet()) {
      if (used.contains(e.getKey()) || mapping.modernIgnored(e.getKey())) continue;
      out.add(Finding.of(screen, subject, e.getKey(), Kind.UNMAPPED_MODERN, "", e.getValue()));
    }
  }

  private static void lists(List<Finding> out, String screen, String subject, ScreenMapping mapping,
      LegacyResult legacy, ModernResult modern) {
    for (ListMap lm : mapping.lists().values()) {
      List<Map<String, String>> lrows = legacy.cursor(lm.cursor());
      List<Map<String, String>> mrows = modern.list(lm.listPath());
      Set<String> legacyCols = new LinkedHashSet<>();
      lrows.forEach(r -> legacyCols.addAll(r.keySet()));
      Set<String> modernFields = new LinkedHashSet<>();
      mrows.forEach(r -> modernFields.addAll(r.keySet()));
      Map<String, String> colToField = new LinkedHashMap<>();
      for (String col : legacyCols) {
        if (lm.ignoredColumns().contains(col)) continue;
        String f = lm.columns().get(col);
        if (f == null) f = autoMatch(col, modernFields);
        if (f == null) {
          if (lrows.stream().anyMatch(r -> !ParityValues.isBlank(r.get(col)))) {
            out.add(Finding.of(screen, subject, lm.cursor() + "." + col, Kind.UNMAPPED_LEGACY,
                firstValue(lrows, col), ""));
          }
          continue;
        }
        colToField.put(col, f);
      }
      if (!lrows.isEmpty()) {
        for (String f : modernFields) {
          if (colToField.containsValue(f) || lm.ignoredFields().stream().anyMatch(f::matches)) continue;
          out.add(Finding.of(screen, subject, lm.listPath() + "[]." + f, Kind.UNMAPPED_MODERN, "",
              firstValue(mrows, f)));
        }
      }
      List<Map<String, String>> renamed = new ArrayList<>();
      for (Map<String, String> r : lrows) {
        Map<String, String> n = new LinkedHashMap<>();
        colToField.forEach((col, f) -> n.put(f, r.get(col)));
        renamed.add(n);
      }
      out.addAll(RowMatcher.compare(screen, subject, lm.cursor(), renamed, mrows, lm.keyFields(),
          new LinkedHashSet<>(colToField.values()), lm.ordered()));
    }
    for (Map.Entry<String, List<Map<String, String>>> c : legacy.cursors().entrySet()) {
      if (mapping.lists().containsKey(c.getKey()) || mapping.legacyIgnored(c.getKey())) continue;
      if (!c.getValue().isEmpty()) {
        out.add(Finding.of(screen, subject, c.getKey(), Kind.UNMAPPED_LEGACY, c.getValue().size() + " rows", ""));
      }
    }
    Set<String> mappedLists = new HashSet<>();
    mapping.lists().values().forEach(lm -> mappedLists.add(lm.listPath()));
    for (Map.Entry<String, List<Map<String, String>>> l : modern.lists().entrySet()) {
      if (mappedLists.contains(l.getKey()) || mapping.modernIgnored(l.getKey()) || l.getValue().isEmpty()) continue;
      out.add(Finding.of(screen, subject, l.getKey() + "[]", Kind.UNMAPPED_MODERN, "", l.getValue().size() + " rows"));
    }
  }

  /** The modern path whose leaf has the same {@link ParityNames#key} as the legacy name; shortest path wins. */
  static String autoMatch(String legacyName, Set<String> modernPaths) {
    String k = ParityNames.key(legacyName);
    String best = null;
    for (String p : modernPaths) {
      if (ParityNames.key(ParityNames.leaf(p)).equals(k) && (best == null || p.length() < best.length())) best = p;
    }
    return best;
  }

  private static String firstValue(List<Map<String, String>> rows, String col) {
    return rows.stream().map(r -> r.get(col)).filter(v -> !ParityValues.isBlank(v)).findFirst().orElse("");
  }

  private static boolean onlyWarnings(String message) {
    for (String t : message.split(";")) {
      if (!t.isBlank() && !t.strip().endsWith("~W")) return false;
    }
    return true;
  }

  private static String modernOutcome(ModernResult m) {
    return m.exception() != null ? m.exception() : String.join("; ", m.errorKeys());
  }

  static String rootMessage(Throwable t) {
    Throwable r = t;
    while (r.getCause() != null && r.getCause() != r) r = r.getCause();
    String msg = r.getMessage() == null ? r.getClass().getSimpleName() : r.getMessage();
    return msg.length() > 300 ? msg.substring(0, 300) + "..." : msg;
  }
}
