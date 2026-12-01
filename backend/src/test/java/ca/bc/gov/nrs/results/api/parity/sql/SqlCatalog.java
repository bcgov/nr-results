package ca.bc.gov.nrs.results.api.parity.sql;

import ca.bc.gov.nrs.results.api.ResultsApiResourceApplication;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.Kind;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.SqlConstant;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Every statement the backend can issue that this check can see: complete SQL constants from the
 * compiled classes, plus the runtime-built statements {@link DynamicSqlDriver} records. Also lists
 * the fragment/template pieces that no recorded statement contains (not covered).
 */
public record SqlCatalog(
    List<Entry> statements,
    List<SqlConstant> fragments,
    List<SqlConstant> uncovered,
    List<String> driverProblems) {

  /** Where a statement came from. */
  public enum Source { STATIC, DYNAMIC }

  /** One statement to check; {@code owner} is the outer class that holds or issued it. */
  public record Entry(String owner, Source source, String sql) {}

  private static final Pattern NAMED = Pattern.compile("(?<![:\\w]):[A-Za-z_][A-Za-z0-9_]*");
  private static final Pattern HOLES = Pattern.compile("\u0001|%(\\d+\\$)?[sd]");
  private static final Pattern BIND_LIST = Pattern.compile("\\?(\\s*,\\s*\\?)+");
  private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_$#.]+");
  private static final int MIN_WORDS = 3;

  /** The main classes directory of this build ({@code <build.dir>/classes}). */
  public static Path mainClasses() {
    try {
      return Path.of(ResultsApiResourceApplication.class.getProtectionDomain().getCodeSource()
          .getLocation().toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Scans {@code classes}, drives the dynamic classes, and builds the catalog. */
  public static SqlCatalog build(Path classes) {
    List<SqlConstant> constants = SqlConstantExtractor.scanDirectory(classes.resolve(
        DynamicSqlDriver.ROOT.replace('.', '/')));
    constants = constants.stream().filter(c -> !c.owner().startsWith(DynamicSqlDriver.ROOT + "parity.")).toList();
    Set<String> owners = new TreeSet<>();
    Set<String> dynamicOwners = new TreeSet<>();
    for (SqlConstant c : constants) {
      owners.add(c.owner());
      if (c.kind() != Kind.STATEMENT) {
        dynamicOwners.add(c.owner());
      }
    }
    try (DynamicSqlDriver driver = new DynamicSqlDriver(owners)) {
      List<DynamicSqlDriver.Issued> issued = new ArrayList<>(driver.drive(dynamicOwners));
      List<String> problems = new ArrayList<>(driver.problems());
      issued.addAll(SqlSamples.run(driver, problems));
      problems.addAll(driver.problems().subList(Math.min(driver.problems().size(), problems.size()), driver.problems().size()));
      return assemble(constants, issued, problems);
    }
  }

  /** Pure assembly step (unit-tested). */
  static SqlCatalog assemble(
      List<SqlConstant> constants, List<DynamicSqlDriver.Issued> issued, List<String> problems) {
    Map<String, Entry> byText = new LinkedHashMap<>();
    List<SqlConstant> fragments = new ArrayList<>();
    for (SqlConstant c : constants) {
      if (c.kind() == Kind.STATEMENT) {
        byText.putIfAbsent(normalize(c.sql()), new Entry(c.owner(), Source.STATIC, c.sql().strip()));
      } else {
        fragments.add(c);
      }
    }
    List<String> recordedWords = new ArrayList<>();
    for (DynamicSqlDriver.Issued i : issued) {
      String n = normalize(i.sql());
      recordedWords.add(words(i.sql()));
      // Recorded text has ? where the constant has :name; key on the bind-neutral form.
      byText.putIfAbsent(n, new Entry(i.owner(), Source.DYNAMIC, i.sql().strip()));
    }
    List<SqlConstant> uncovered = new ArrayList<>();
    for (SqlConstant f : fragments) {
      if (!covered(f.sql(), recordedWords)) {
        uncovered.add(f);
      }
    }
    // A static statement and its recorded twin normalise the same and are kept once (static wins).
    return new SqlCatalog(new ArrayList<>(byText.values()), fragments, uncovered, problems);
  }

  /**
   * True when every sizeable literal piece of the fragment appears, as a word sequence, in some
   * recorded statement. Binds and punctuation are ignored (Spring expands {@code :name} to
   * {@code ?} and IN lists to several); words cut by a runtime hole are not compared.
   */
  static boolean covered(String fragment, List<String> recordedWords) {
    java.util.regex.Matcher hole = HOLES.matcher(fragment);
    int start = 0;
    List<String[]> pieces = new ArrayList<>();
    while (hole.find()) {
      pieces.add(new String[] {fragment.substring(start, hole.start()), start > 0 ? "h" : "", "h"});
      start = hole.end();
    }
    pieces.add(new String[] {fragment.substring(start), start > 0 ? "h" : "", ""});
    for (String[] piece : pieces) {
      List<String> w = new ArrayList<>(List.of(words(piece[0]).strip().split(" ")));
      w.removeIf(String::isEmpty);
      if (!piece[1].isEmpty() && !w.isEmpty() && !Character.isWhitespace(piece[0].charAt(0))) {
        w.remove(0);
      }
      if (!piece[2].isEmpty() && !w.isEmpty()
          && !Character.isWhitespace(piece[0].charAt(piece[0].length() - 1))) {
        w.remove(w.size() - 1);
      }
      if (w.size() < MIN_WORDS) {
        continue;
      }
      String needle = " " + String.join(" ", w) + " ";
      if (recordedWords.stream().noneMatch(r -> r.contains(needle))) {
        return false;
      }
    }
    return true;
  }

  /** The SQL's words (identifiers, keywords, numbers, literals' words), binds dropped, space-joined and padded. */
  static String words(String sql) {
    StringBuilder b = new StringBuilder(" ");
    java.util.regex.Matcher m = WORD.matcher(sql);
    while (m.find()) {
      if (m.start() > 0 && sql.charAt(m.start() - 1) == ':') {
        continue;
      }
      b.append(m.group().toUpperCase(Locale.ROOT)).append(' ');
    }
    return b.toString();
  }

  /** Upper case, single spaces, binds as {@code ?} and bind lists as one {@code ?}. */
  static String normalize(String sql) {
    String s = NAMED.matcher(sql).replaceAll("?");
    s = BIND_LIST.matcher(s).replaceAll("?");
    return s.replaceAll("\\s+", " ").strip().toUpperCase(Locale.ROOT);
  }

  /** Fragment/template counts per owner class. */
  public Map<String, Integer> fragmentOwners() {
    Map<String, Integer> out = new TreeMap<>();
    fragments.forEach(f -> out.merge(f.owner(), 1, Integer::sum));
    return out;
  }
}
