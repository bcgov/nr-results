package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Matches two row sets (legacy rows already renamed to the new field names) and reports missing / extra rows,
 * cell differences and order differences.
 *
 * <p>With key fields, rows pair by key (duplicate keys pair by occurrence). Without, rows pair by their whole
 * content first, and the leftovers pair by position so a single changed cell shows as a VALUE rather than a
 * missing row plus an extra row.
 */
public final class RowMatcher {

  private RowMatcher() {}

  public static List<Finding> compare(String screen, String subject, String where,
      List<Map<String, String>> legacy, List<Map<String, String>> modern, List<String> keyFields,
      Collection<String> fields, boolean ordered) {
    List<Finding> out = new ArrayList<>();
    List<String> compared = List.copyOf(fields);
    List<String> keyOn = keyFields.isEmpty() ? compared : keyFields;
    LinkedHashMap<String, Map<String, String>> l = keyed(legacy, keyOn);
    LinkedHashMap<String, Map<String, String>> m = keyed(modern, keyOn);

    List<String> legacyOrder = new ArrayList<>();
    List<String> modernOrder = new ArrayList<>();
    for (String k : l.keySet()) if (m.containsKey(k)) legacyOrder.add(k);
    for (String k : m.keySet()) if (l.containsKey(k)) modernOrder.add(k);

    for (String k : legacyOrder) {
      cells(out, screen, subject, where + "[" + label(keyFields, k) + "]", l.get(k), m.get(k), compared);
    }
    List<String> missing = l.keySet().stream().filter(k -> !m.containsKey(k)).toList();
    List<String> extra = m.keySet().stream().filter(k -> !l.containsKey(k)).toList();
    if (keyFields.isEmpty()) {
      int pairs = Math.min(missing.size(), extra.size());
      for (int i = 0; i < pairs; i++) {
        cells(out, screen, subject, where + "[#" + (i + 1) + " unmatched]", l.get(missing.get(i)),
            m.get(extra.get(i)), compared);
      }
      missing = missing.subList(pairs, missing.size());
      extra = extra.subList(pairs, extra.size());
    }
    for (String k : missing) {
      out.add(Finding.of(screen, subject, where + "[" + label(keyFields, k) + "]", Kind.MISSING_ROW,
          render(l.get(k), compared), "(no row)"));
    }
    for (String k : extra) {
      out.add(Finding.of(screen, subject, where + "[" + label(keyFields, k) + "]", Kind.EXTRA_ROW,
          "(no row)", render(m.get(k), compared)));
    }
    if (ordered && !legacyOrder.equals(modernOrder)) {
      out.add(Finding.of(screen, subject, where, Kind.ORDER, shortList(keyFields, legacyOrder),
          shortList(keyFields, modernOrder)));
    }
    return out;
  }

  private static void cells(List<Finding> out, String screen, String subject, String where,
      Map<String, String> l, Map<String, String> m, List<String> fields) {
    for (String f : fields) {
      String lv = l.get(f);
      String mv = m.get(f);
      switch (ParityValues.compare(lv, mv)) {
        case EQUAL -> { }
        case FORMAT -> out.add(Finding.of(screen, subject, where + "." + f, Kind.FORMAT, lv, mv));
        case DIFFERENT -> out.add(Finding.of(screen, subject, where + "." + f, Kind.VALUE, lv, mv));
      }
    }
  }

  static LinkedHashMap<String, Map<String, String>> keyed(List<Map<String, String>> rows, List<String> keyOn) {
    LinkedHashMap<String, Map<String, String>> out = new LinkedHashMap<>();
    Map<String, Integer> seen = new HashMap<>();
    for (Map<String, String> r : rows) {
      String base = keyOn.stream().map(f -> ParityValues.canonical(r.get(f))).collect(Collectors.joining("|"));
      int n = seen.merge(base, 1, Integer::sum);
      out.put(n == 1 ? base : base + "#" + n, r);
    }
    return out;
  }

  private static String label(List<String> keyFields, String key) {
    if (keyFields.isEmpty()) return "row";
    String[] parts = key.split("\\|", -1);
    List<String> bits = new ArrayList<>();
    for (int i = 0; i < keyFields.size(); i++) {
      bits.add(keyFields.get(i) + "=" + (i < parts.length ? parts[i] : ""));
    }
    return String.join(",", bits);
  }

  private static String render(Map<String, String> row, List<String> fields) {
    return fields.stream().filter(f -> !ParityValues.isBlank(row.get(f)))
        .map(f -> f + "=" + row.get(f)).collect(Collectors.joining(", "));
  }

  private static String shortList(List<String> keyFields, List<String> keys) {
    List<String> labels = keys.stream().limit(15).map(k -> keyFields.isEmpty() ? "#" + Integer.toHexString(k.hashCode()) : k)
        .toList();
    return String.join(" ; ", labels) + (keys.size() > 15 ? " ; ..." : "");
  }
}
