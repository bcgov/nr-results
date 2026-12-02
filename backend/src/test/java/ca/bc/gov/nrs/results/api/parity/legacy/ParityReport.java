package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Severity;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Collects findings per screen / scenario and case, and writes {@code <name>.md} and {@code <name>.json}
 * in {@link #directory()}.
 */
public final class ParityReport {

  /** One case (an opening, a criterion) of a screen and whether it ran. */
  public record Case(String screen, String subject, String status, String detail) {}

  private final String title;
  private final Map<String, String> context = new LinkedHashMap<>();
  private final List<Case> cases = new ArrayList<>();
  private final List<Finding> findings = new ArrayList<>();
  private final ExpectedDifferences expected;

  public ParityReport(String title, ExpectedDifferences expected) {
    this.title = title;
    this.expected = expected;
  }

  public ParityReport context(String key, Object value) {
    context.put(key, String.valueOf(value));
    return this;
  }

  /** Records a compared case and its findings (classified against the allow-list). */
  public synchronized void compared(String screen, String subject, List<Finding> found) {
    List<Finding> classified = expected.classify(found);
    findings.addAll(classified);
    long fails = classified.stream().filter(Finding::isUnexpectedFailure).count();
    cases.add(new Case(screen, subject, fails == 0 ? "match" : "MISMATCH", fails == 0 ? "" : fails + " unexpected"));
  }

  /** Records a case that could not run. */
  public synchronized void skipped(String screen, String subject, String why) {
    cases.add(new Case(screen, subject, "skipped", why));
  }

  public List<Finding> findings() {
    return List.copyOf(findings);
  }

  public List<Case> cases() {
    return List.copyOf(cases);
  }

  public long unexpectedFailures() {
    return findings.stream().filter(Finding::isUnexpectedFailure).count();
  }

  /**
   * {@code <build dir>/parity}: next to the compiled test classes ({@code target/parity}, or
   * {@code target-x/parity} with {@code -Dbuild.dir=target-x}), as the SQL check does; system property
   * {@code parity.report.dir} overrides it.
   */
  public static Path directory() {
    String override = System.getProperty("parity.report.dir");
    if (override != null && !override.isBlank()) return Path.of(override);
    try {
      Path classes = Path.of(ParityReport.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      if (Files.isDirectory(classes) && classes.getParent() != null) return classes.getParent().resolve("parity");
    } catch (Exception e) {
      // fall through
    }
    return Path.of("target", "parity");
  }

  /** Writes {@code <dir>/<name>.md} and {@code .json}; returns the markdown path. */
  public Path write(String name) throws IOException {
    Path dir = directory();
    Files.createDirectories(dir);
    Path md = dir.resolve(name + ".md");
    Files.writeString(md, markdown(), StandardCharsets.UTF_8);
    Map<String, Object> json = new LinkedHashMap<>();
    json.put("title", title);
    json.put("context", context);
    json.put("summary", summary());
    json.put("cases", cases);
    json.put("findings", findings);
    JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build()
        .writeValue(dir.resolve(name + ".json").toFile(), json);
    return md;
  }

  List<Map<String, Object>> summary() {
    List<Map<String, Object>> rows = new ArrayList<>();
    for (String screen : screens()) {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("screen", screen);
      r.put("cases", cases.stream().filter(c -> c.screen().equals(screen)).count());
      r.put("skipped", cases.stream().filter(c -> c.screen().equals(screen) && c.status().equals("skipped")).count());
      r.put("unexpected", count(screen, Finding::isUnexpectedFailure));
      r.put("expected", count(screen, f -> f.isExpected() && f.kind().severity != Severity.INFO));
      r.put("order", count(screen, f -> !f.isExpected() && f.kind() == Kind.ORDER));
      r.put("format", count(screen, f -> !f.isExpected() && f.kind() == Kind.FORMAT));
      r.put("unmapped", count(screen, f -> f.kind() == Kind.UNMAPPED_LEGACY || f.kind() == Kind.UNMAPPED_MODERN));
      rows.add(r);
    }
    return rows;
  }

  private long count(String screen, Predicate<Finding> p) {
    return findings.stream().filter(f -> f.screen().equals(screen)).filter(p).count();
  }

  private Set<String> screens() {
    Set<String> s = new LinkedHashSet<>();
    cases.forEach(c -> s.add(c.screen()));
    findings.forEach(f -> s.add(f.screen()));
    return s;
  }

  String markdown() {
    StringBuilder b = new StringBuilder();
    b.append("# ").append(title).append("\n\n");
    b.append("Generated ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).substring(0, 19))
        .append(". How to read this report: `docs/parity-testing.md` (Legacy parity).\n\n");
    context.forEach((k, v) -> b.append("- ").append(k).append(": ").append(cell(v, 400)).append('\n'));
    b.append("\n## Summary\n\n");
    b.append("| Screen | Cases | Skipped | Unexpected | Expected (register) | Order | Format only | Unmapped |\n");
    b.append("|---|---|---|---|---|---|---|---|\n");
    for (Map<String, Object> r : summary()) {
      b.append("| ").append(r.get("screen")).append(" | ").append(r.get("cases")).append(" | ")
          .append(r.get("skipped")).append(" | ").append(r.get("unexpected")).append(" | ")
          .append(r.get("expected")).append(" | ").append(r.get("order")).append(" | ")
          .append(r.get("format")).append(" | ").append(r.get("unmapped")).append(" |\n");
    }
    for (String screen : screens()) {
      b.append("\n## ").append(screen).append("\n\n");
      List<Case> sc = cases.stream().filter(c -> c.screen().equals(screen)).toList();
      if (!sc.isEmpty()) {
        b.append("Cases: ");
        List<String> parts = new ArrayList<>();
        for (Case c : sc) parts.add(c.subject() + " " + c.status() + (c.detail().isEmpty() ? "" : " (" + c.detail() + ")"));
        b.append(cell(String.join("; ", parts), 4000)).append("\n");
      }
      section(b, "Unexpected differences", screen, Finding::isUnexpectedFailure, false, 500);
      section(b, "Order differences (legacy order was often undefined)", screen,
          f -> !f.isExpected() && f.kind() == Kind.ORDER, false, 100);
      section(b, "Expected differences (register)", screen,
          f -> f.isExpected() && f.kind().severity != Severity.INFO, true, 200);
      section(b, "Format-only differences", screen, f -> !f.isExpected() && f.kind() == Kind.FORMAT, false, 50);
      unmapped(b, screen);
      section(b, "Skipped / informational", screen, f -> f.kind() == Kind.SKIPPED, false, 50);
    }
    return b.toString();
  }

  private void section(StringBuilder b, String heading, String screen, Predicate<Finding> p, boolean withRegister,
      int limit) {
    List<Finding> fs = findings.stream().filter(f -> f.screen().equals(screen)).filter(p).toList();
    if (fs.isEmpty()) return;
    b.append("\n### ").append(heading).append(" (").append(fs.size()).append(")\n\n");
    b.append(withRegister ? "| Register | Case | Where | Kind | Legacy | New | Note |\n|---|---|---|---|---|---|---|\n"
        : "| Case | Where | Kind | Legacy | New |\n|---|---|---|---|---|\n");
    fs.stream().limit(limit).forEach(f -> {
      b.append("| ");
      if (withRegister) b.append(f.register()).append(" | ");
      b.append(cell(f.subject(), 60)).append(" | ").append(cell(f.location(), 120)).append(" | ")
          .append(f.kind()).append(" | ").append(cell(f.legacy(), 160)).append(" | ").append(cell(f.modern(), 160));
      if (withRegister) b.append(" | ").append(cell(f.note(), 160));
      b.append(" |\n");
    });
    if (fs.size() > limit) b.append("\n(").append(fs.size() - limit).append(" more in the JSON report)\n");
  }

  private void unmapped(StringBuilder b, String screen) {
    Map<String, Finding> unique = new LinkedHashMap<>();
    findings.stream().filter(f -> f.screen().equals(screen))
        .filter(f -> f.kind() == Kind.UNMAPPED_LEGACY || f.kind() == Kind.UNMAPPED_MODERN)
        .forEach(f -> unique.putIfAbsent(f.kind() + " " + f.location().replaceAll("\\[[^]]*]", "[]"), f));
    if (unique.isEmpty()) return;
    b.append("\n### Unmapped fields (").append(unique.size())
        .append("; add an alias / ignore in the screen mapping)\n\n| Side | Where | Sample |\n|---|---|---|\n");
    unique.values().forEach(f -> b.append("| ").append(f.kind() == Kind.UNMAPPED_LEGACY ? "legacy" : "new")
        .append(" | ").append(cell(f.location(), 120)).append(" | ")
        .append(cell(f.kind() == Kind.UNMAPPED_LEGACY ? f.legacy() : f.modern(), 120)).append(" |\n"));
  }

  static String cell(String s, int max) {
    if (s == null) return "";
    String t = s.replace("\r", " ").replace("\n", " ").replace("|", "\\|");
    return t.length() > max ? t.substring(0, max) + "…" : t;
  }
}
