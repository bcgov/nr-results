package ca.bc.gov.nrs.results.api.parity.sql;

import ca.bc.gov.nrs.results.api.parity.sql.SqlCatalog.Entry;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.SqlConstant;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The SQL check report: {@code sql-check.md} for people, {@code sql-check.json} for tools.
 * Failures are grouped by owning class with the ORA message and the statement as checked.
 */
public final class SqlCheckReport {

  /** Outcome of one statement. */
  public enum Status { OK, FAILED, SKIPPED }

  /** One checked statement. {@code checkedSql} is what was explained (binds rewritten). */
  public record Result(Entry entry, Status status, String message, String checkedSql) {

    /** The leading ORA code of the message ({@code ORA-00904}), or "other". */
    public String oraCode() {
      Matcher m = ORA.matcher(message == null ? "" : message);
      return m.find() ? m.group() : "other";
    }
  }

  private static final Pattern ORA = Pattern.compile("ORA-\\d{5}");

  private final SqlCatalog catalog;
  private final List<Result> results;
  private final Map<String, String> environment;

  /**
   * @param environment facts about the run (database user, PLAN_TABLE, bind mode), shown as is
   */
  public SqlCheckReport(SqlCatalog catalog, List<Result> results, Map<String, String> environment) {
    this.catalog = catalog;
    this.results = List.copyOf(results);
    this.environment = new LinkedHashMap<>(environment);
  }

  public List<Result> failures() {
    return results.stream().filter(r -> r.status() == Status.FAILED).toList();
  }

  public long count(Status s) {
    return results.stream().filter(r -> r.status() == s).count();
  }

  /** One paragraph for the test failure message and the console. */
  public String summary() {
    Map<String, Integer> byCode = new TreeMap<>();
    failures().forEach(f -> byCode.merge(f.oraCode(), 1, Integer::sum));
    StringBuilder b = new StringBuilder();
    b.append(results.size()).append(" statements: ").append(count(Status.OK)).append(" ok, ")
        .append(count(Status.FAILED)).append(" failed, ").append(count(Status.SKIPPED)).append(" skipped; ")
        .append(catalog.uncovered().size()).append(" dynamic fragments not covered.");
    if (!byCode.isEmpty()) {
      b.append(" Failures by code: ").append(byCode).append('.');
    }
    List<Result> f = failures();
    for (int i = 0; i < Math.min(15, f.size()); i++) {
      b.append("\n  ").append(simple(f.get(i).entry().owner())).append(": ").append(firstLine(f.get(i).message()));
    }
    if (f.size() > 15) {
      b.append("\n  ... ").append(f.size() - 15).append(" more in sql-check.md");
    }
    return b.toString();
  }

  /** Writes {@code sql-check.md} and {@code sql-check.json} into {@code dir}. */
  public void write(Path dir) throws IOException {
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("sql-check.md"), markdown());
    ObjectMapper json = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    Files.writeString(dir.resolve("sql-check.json"), json.writeValueAsString(jsonModel()));
  }

  String markdown() {
    StringBuilder b = new StringBuilder("# SQL check\n\n");
    b.append("Every statement the backend can issue, explained (not executed) against Oracle with")
        .append(" `EXPLAIN PLAN`. See docs/parity-testing.md, \"SQL check\".\n\n");
    b.append("| | Count |\n|---|---|\n");
    b.append("| Statements checked | ").append(results.size()).append(" |\n");
    b.append("| From constants (static) | ").append(countSource(SqlCatalog.Source.STATIC)).append(" |\n");
    b.append("| Built at runtime (dynamic) | ").append(countSource(SqlCatalog.Source.DYNAMIC)).append(" |\n");
    b.append("| OK | ").append(count(Status.OK)).append(" |\n");
    b.append("| **Failed** | ").append(count(Status.FAILED)).append(" |\n");
    b.append("| Skipped (EXPLAIN cannot take them) | ").append(count(Status.SKIPPED)).append(" |\n");
    b.append("| Fragment/template constants | ").append(catalog.fragments().size()).append(" |\n");
    b.append("| Fragments not covered by any built statement | ").append(catalog.uncovered().size()).append(" |\n\n");
    if (!environment.isEmpty()) {
      b.append("## Run\n\n");
      environment.forEach((k, v) -> b.append("- ").append(k).append(": ").append(v).append('\n'));
      b.append('\n');
    }

    b.append("## Failures by class\n\n");
    Map<String, List<Result>> byOwner = new TreeMap<>();
    failures().forEach(f -> byOwner.computeIfAbsent(f.entry().owner(), k -> new ArrayList<>()).add(f));
    if (byOwner.isEmpty()) {
      b.append("None.\n\n");
    }
    for (Map.Entry<String, List<Result>> e : byOwner.entrySet()) {
      b.append("### ").append(e.getKey()).append(" (").append(e.getValue().size()).append(")\n\n");
      for (Result r : e.getValue()) {
        b.append("- **").append(r.oraCode()).append("** ").append(firstLine(r.message()))
            .append(" _(").append(r.entry().source().name().toLowerCase()).append(")_\n\n");
        b.append("  ```sql\n  ").append(oneLine(r.entry().sql())).append("\n  ```\n\n");
      }
    }

    b.append("## Skipped\n\n");
    List<Result> skipped = results.stream().filter(r -> r.status() == Status.SKIPPED).toList();
    if (skipped.isEmpty()) {
      b.append("None.\n\n");
    }
    for (Result r : skipped) {
      b.append("- ").append(r.entry().owner()).append(": ").append(r.message()).append("\n\n  ```sql\n  ")
          .append(oneLine(r.entry().sql())).append("\n  ```\n\n");
    }

    b.append("## Dynamic SQL not covered\n\n");
    b.append("Fragments and templates (SQL built at runtime) whose text appears in no statement the")
        .append(" driver or the samples produced. Their final statements were not checked: add a")
        .append(" sample in `SqlSamples`.\n\n");
    if (catalog.uncovered().isEmpty()) {
      b.append("None.\n\n");
    }
    for (SqlConstant u : catalog.uncovered()) {
      b.append("- ").append(u.owner()).append(" (").append(u.kind().name().toLowerCase()).append("): `")
          .append(oneLine(u.sql()).replace('\u0001', '#').replace("`", "'")).append("`\n");
    }
    b.append("\n### Classes that build SQL at runtime\n\n");
    b.append("Not checkable statically; their statements were produced by `DynamicSqlDriver`")
        .append(" and `SqlSamples` and are in the counts above as dynamic.\n\n| Class | Fragments/templates |\n|---|---|\n");
    catalog.fragmentOwners().forEach((k, v) -> b.append("| ").append(k).append(" | ").append(v).append(" |\n"));
    if (!catalog.driverProblems().isEmpty()) {
      b.append("\n### Driver notes\n\n");
      catalog.driverProblems().forEach(p -> b.append("- ").append(p).append('\n'));
    }
    return b.toString();
  }

  private Map<String, Object> jsonModel() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("environment", environment);
    Map<String, Object> counts = new LinkedHashMap<>();
    counts.put("statements", results.size());
    counts.put("static", countSource(SqlCatalog.Source.STATIC));
    counts.put("dynamic", countSource(SqlCatalog.Source.DYNAMIC));
    for (Status s : Status.values()) {
      counts.put(s.name().toLowerCase(), count(s));
    }
    counts.put("fragments", catalog.fragments().size());
    counts.put("uncoveredFragments", catalog.uncovered().size());
    m.put("counts", counts);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (Result r : results) {
      if (r.status() == Status.OK) {
        continue;
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("status", r.status().name());
      row.put("owner", r.entry().owner());
      row.put("source", r.entry().source().name());
      row.put("code", r.status() == Status.FAILED ? r.oraCode() : null);
      row.put("message", r.message());
      row.put("sql", r.entry().sql());
      row.put("checkedSql", r.checkedSql());
      rows.add(row);
    }
    m.put("notOk", rows);
    m.put("uncovered", catalog.uncovered().stream()
        .map(u -> Map.of("owner", u.owner(), "kind", u.kind().name(), "sql", u.sql().replace('\u0001', '#')))
        .toList());
    m.put("fragmentOwners", catalog.fragmentOwners());
    m.put("driverNotes", catalog.driverProblems());
    return m;
  }

  private long countSource(SqlCatalog.Source s) {
    return results.stream().filter(r -> r.entry().source() == s).count();
  }

  private static String oneLine(String s) {
    return s == null ? "" : s.replaceAll("\\s+", " ").strip();
  }

  private static String firstLine(String s) {
    if (s == null) {
      return "";
    }
    int nl = s.indexOf('\n');
    return (nl < 0 ? s : s.substring(0, nl)).strip();
  }

  private static String simple(String className) {
    return className.substring(className.lastIndexOf('.') + 1);
  }
}
