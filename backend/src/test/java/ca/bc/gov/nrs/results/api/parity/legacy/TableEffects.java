package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The effect of a write on a set of tables (before/after snapshots → inserted, updated, deleted rows) and the
 * comparison of two effects (legacy proc vs new service on the same starting data).
 *
 * <p>Generated values are neutralised so the two runs compare: primary keys of inserted rows and columns that
 * reference them ({@link Table#refs}) become {@code <TABLE#n>} (n = order of the new key), any date-time inside
 * the run window becomes {@code <now>} (a date equal to the run day {@code <today>}), and {@link #ALWAYS_IGNORED}
 * plus each table's ignored columns are dropped.
 */
public final class TableEffects {

  /** Audit timestamps: always different between two runs. */
  public static final Set<String> ALWAYS_IGNORED = Set.of("ENTRY_TIMESTAMP", "UPDATE_TIMESTAMP");

  /**
   * One table to watch.
   *
   * @param name    table name, e.g. {@code THE.CUT_BLOCK_OPEN_ADMIN}
   * @param where   predicate selecting the rows a scenario can touch, with named parameters
   *                ({@code opening_id = :openingId}); rows that move out of it (unlinked) must stay selected, so
   *                prefer a key list over a mutable column where the scenario changes it
   * @param pk      primary key columns
   * @param ignored more columns to ignore
   * @param refs    column → table whose generated key it holds (e.g. {@code RESULTS_AUDIT_EVENT_ID} →
   *                {@code THE.RESULTS_AUDIT_EVENT})
   */
  public record Table(String name, String where, List<String> pk, Set<String> ignored, Map<String, String> refs) {
    public Table {
      name = name.toUpperCase(Locale.ROOT);
      pk = pk.stream().map(c -> c.toUpperCase(Locale.ROOT)).toList();
      ignored = ignored.stream().map(c -> c.toUpperCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
      Map<String, String> r = new LinkedHashMap<>();
      refs.forEach((k, v) -> r.put(k.toUpperCase(Locale.ROOT), v.toUpperCase(Locale.ROOT)));
      refs = r;
    }

    public static Table of(String name, String where, String... pk) {
      return new Table(name, where, List.of(pk), Set.of(), Map.of());
    }

    public Table ignoring(String... cols) {
      Set<String> s = new LinkedHashSet<>(ignored);
      s.addAll(List.of(cols));
      return new Table(name, where, pk, s, refs);
    }

    public Table ref(String column, String table) {
      Map<String, String> r = new LinkedHashMap<>(refs);
      r.put(column, table);
      return new Table(name, where, pk, ignored, r);
    }

    String key(Map<String, String> row) {
      return pk.stream().map(c -> c + "=" + row.get(c)).collect(Collectors.joining(","));
    }
  }

  /** Rows of every watched table: table → (pk text → column → value). */
  public record Snapshot(Map<String, Map<String, Map<String, String>>> tables) {
    public Map<String, Map<String, String>> rows(String table) {
      return tables.getOrDefault(table.toUpperCase(Locale.ROOT), Map.of());
    }
  }

  /** What changed in one table. */
  public record Change(List<Map<String, String>> inserted, Map<String, Map<String, String>> updatedAfter,
      Set<String> deleted) {

    public boolean isEmpty() {
      return inserted.isEmpty() && updatedAfter.isEmpty() && deleted.isEmpty();
    }

    public String describe() {
      return inserted.size() + " inserted, " + updatedAfter.size() + " updated, " + deleted.size() + " deleted";
    }
  }

  /** The window of the run: date-times inside it are "now". */
  public record Window(LocalDateTime from, LocalDateTime to) {}

  private TableEffects() {}

  /** Builds a snapshot row map keyed by the table's primary key. */
  public static Map<String, Map<String, String>> keyRows(Table t, List<Map<String, String>> rows) {
    Map<String, Map<String, String>> out = new TreeMap<>();
    for (Map<String, String> r : rows) {
      Map<String, String> up = new LinkedHashMap<>();
      r.forEach((k, v) -> up.put(k.toUpperCase(Locale.ROOT), v));
      out.put(t.key(up), up);
    }
    return out;
  }

  /** Effects per table, generated values neutralised. */
  public static Map<String, Change> effects(List<Table> tables, Snapshot before, Snapshot after, Window window) {
    Map<String, Map<String, String>> labels = new HashMap<>();
    for (Table t : tables) {
      List<String> newKeys = after.rows(t.name()).keySet().stream()
          .filter(k -> !before.rows(t.name()).containsKey(k)).sorted(numericFirst()).toList();
      Map<String, String> byId = new HashMap<>();
      int n = 0;
      for (String k : newKeys) {
        n++;
        if (t.pk().size() == 1) byId.put(after.rows(t.name()).get(k).get(t.pk().get(0)), "<" + shortName(t) + "#" + n + ">");
      }
      labels.put(t.name(), byId);
    }
    Map<String, Change> out = new LinkedHashMap<>();
    for (Table t : tables) {
      Map<String, Map<String, String>> b = before.rows(t.name());
      Map<String, Map<String, String>> a = after.rows(t.name());
      List<Map<String, String>> inserted = new ArrayList<>();
      Map<String, Map<String, String>> updated = new TreeMap<>();
      Set<String> deleted = new LinkedHashSet<>();
      for (Map.Entry<String, Map<String, String>> e : a.entrySet()) {
        Map<String, String> old = b.get(e.getKey());
        if (old == null) {
          inserted.add(neutral(t, e.getValue(), labels, window, true));
        } else {
          Map<String, String> no = neutral(t, old, labels, window, false);
          Map<String, String> nn = neutral(t, e.getValue(), labels, window, false);
          if (!no.equals(nn) || !old.equals(e.getValue())) updated.put(e.getKey(), nn);
        }
      }
      for (String k : b.keySet()) if (!a.containsKey(k)) deleted.add(k);
      out.put(t.name(), new Change(inserted, updated, deleted));
    }
    return out;
  }

  /**
   * Compares the legacy run's effects with the new run's.
   *
   * @param legacyAfter / modernAfter the after-snapshots, so a row updated by one side only compares with the
   *                    other side's (unchanged) row
   */
  public static List<Finding> compare(String scenario, String subject, List<Table> tables,
      Map<String, Change> legacy, Map<String, Change> modern, Snapshot legacyAfter, Snapshot modernAfter,
      Window legacyWindow, Window modernWindow) {
    List<Finding> out = new ArrayList<>();
    for (Table t : tables) {
      Change l = legacy.get(t.name());
      Change m = modern.get(t.name());
      Set<String> touched = new LinkedHashSet<>(l.updatedAfter().keySet());
      touched.addAll(m.updatedAfter().keySet());
      for (String k : touched) {
        if (l.deleted().contains(k) || m.deleted().contains(k)) continue;
        Map<String, String> lr = neutral(t, legacyAfter.rows(t.name()).get(k), Map.of(), legacyWindow, false);
        Map<String, String> mr = neutral(t, modernAfter.rows(t.name()).get(k), Map.of(), modernWindow, false);
        Set<String> cols = new LinkedHashSet<>(lr.keySet());
        cols.addAll(mr.keySet());
        for (String c : cols) {
          String lv = lr.get(c);
          String mv = mr.get(c);
          if (!java.util.Objects.equals(lv, mv)) {
            out.add(Finding.of(scenario, subject, shortName(t) + "[" + k + "]." + c,
                ParityValues.compare(lv, mv) == ParityValues.Outcome.FORMAT ? Kind.FORMAT : Kind.VALUE, lv, mv));
          }
        }
      }
      for (String k : l.deleted()) {
        if (!m.deleted().contains(k)) {
          out.add(Finding.of(scenario, subject, shortName(t) + "[" + k + "]", Kind.VALUE, "deleted", "kept"));
        }
      }
      for (String k : m.deleted()) {
        if (!l.deleted().contains(k)) {
          out.add(Finding.of(scenario, subject, shortName(t) + "[" + k + "]", Kind.VALUE, "kept", "deleted"));
        }
      }
      Set<String> cols = new LinkedHashSet<>();
      l.inserted().forEach(r -> cols.addAll(r.keySet()));
      m.inserted().forEach(r -> cols.addAll(r.keySet()));
      out.addAll(RowMatcher.compare(scenario, subject, shortName(t) + " inserted", l.inserted(), m.inserted(),
          List.of(), cols, false));
    }
    return out;
  }

  static Map<String, String> neutral(Table t, Map<String, String> row, Map<String, Map<String, String>> labels,
      Window window, boolean inserted) {
    Map<String, String> out = new TreeMap<>();
    if (row == null) return out;
    for (Map.Entry<String, String> e : row.entrySet()) {
      String c = e.getKey().toUpperCase(Locale.ROOT);
      if (ALWAYS_IGNORED.contains(c) || t.ignored().contains(c)) continue;
      String v = e.getValue();
      if (inserted && t.pk().size() == 1 && t.pk().contains(c)) {
        v = labels.getOrDefault(t.name(), Map.of()).getOrDefault(v, "<new>");
      } else if (t.refs().containsKey(c)) {
        String label = labels.getOrDefault(t.refs().get(c), Map.of()).get(v);
        if (label != null) v = label;
      }
      out.put(c, timeless(v, window));
    }
    return out;
  }

  /** A date-time inside the run window → {@code <now>}; the run day as a date → {@code <today>}. */
  static String timeless(String v, Window w) {
    if (v == null || w == null) return v;
    String canon = ParityValues.date(v.strip());
    if (canon == null) return v;
    if (canon.length() == 10) {
      LocalDate d = LocalDate.parse(canon);
      return !d.isBefore(w.from().toLocalDate()) && !d.isAfter(w.to().toLocalDate()) ? "<today>" : v;
    }
    LocalDateTime t = LocalDateTime.parse(canon.replace(' ', 'T'));
    return !t.isBefore(w.from().minusSeconds(2)) && !t.isAfter(w.to().plusSeconds(2)) ? "<now>" : v;
  }

  private static String shortName(Table t) {
    int dot = t.name().indexOf('.');
    return dot < 0 ? t.name() : t.name().substring(dot + 1);
  }

  /** Keys with their numbers zero-padded, so {@code ID=9} sorts before {@code ID=10}. */
  private static Comparator<String> numericFirst() {
    return Comparator.comparing((String k) -> java.util.regex.Pattern.compile("\\d+").matcher(k)
        .replaceAll(m -> "0".repeat(Math.max(0, 20 - m.group().length())) + m.group()));
  }
}
