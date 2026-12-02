package ca.bc.gov.nrs.results.api.parity.sql;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.asm.ClassReader;

/**
 * Pulls every SQL-looking string constant out of compiled classes by reading the class-file
 * constant pool with Spring's repackaged ASM. A compile-time-folded concatenation (text block,
 * {@code "a" + "b"}, {@code static final} pieces) is one constant, so a complete statement written
 * in source as a constant shows up whole here. Strings built at runtime show up as fragments, or as
 * {@code StringConcatFactory} recipes whose dynamic holes are {@code \u0001}; both are classified so
 * the report can list the classes whose SQL cannot be checked statically.
 */
public final class SqlConstantExtractor {

  /** What a constant is, as far as the static check is concerned. */
  public enum Kind {
    /** A complete statement that can be explained as is. */
    STATEMENT,
    /** Starts like SQL but is not a complete statement (built further at runtime). */
    FRAGMENT,
    /** An indy concat recipe or format template with runtime holes. */
    TEMPLATE
  }

  /** One SQL-looking constant and the class (outer class, nested classes folded) that owns it. */
  public record SqlConstant(String owner, String sql, Kind kind) {}

  private static final int CONSTANT_STRING = 8;
  private static final int CONSTANT_LONG = 5;
  private static final int CONSTANT_DOUBLE = 6;
  private static final char CONCAT_HOLE = '\u0001';

  private static final Pattern SQL_START =
      Pattern.compile("^(SELECT|INSERT|UPDATE|DELETE|MERGE|WITH)\\b", Pattern.CASE_INSENSITIVE);

  /** Clause-level pieces that only make sense appended to a larger statement. */
  private static final Pattern FRAGMENT_START = Pattern.compile(
      "^(AND|OR|WHERE|ORDER\\s+BY|GROUP\\s+BY|FROM|(LEFT\\s+|RIGHT\\s+|INNER\\s+|FULL\\s+)?(OUTER\\s+)?JOIN"
          + "|UNION|SET|VALUES|HAVING|FETCH\\s+FIRST|OFFSET)\\s",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_$#]*");

  private SqlConstantExtractor() {}

  /** Scans every class file under {@code root} (a classes directory). */
  public static List<SqlConstant> scanDirectory(Path root) {
    List<SqlConstant> out = new ArrayList<>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path p : files.filter(f -> f.toString().endsWith(".class")).sorted().toList()) {
        out.addAll(scanClass(Files.readAllBytes(p)));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }

  /** Scans one class file. Distinct strings only, in constant-pool order. */
  public static List<SqlConstant> scanClass(byte[] classBytes) {
    ClassReader reader = new ClassReader(classBytes);
    String owner = ownerName(reader.getClassName());
    char[] buf = new char[reader.getMaxStringLength()];
    Set<String> seen = new LinkedHashSet<>();
    for (int i = 1; i < reader.getItemCount(); i++) {
      int offset = reader.getItem(i);
      if (offset == 0) {
        continue;
      }
      int tag = reader.readByte(offset - 1);
      if (tag == CONSTANT_STRING) {
        seen.add(reader.readUTF8(offset, buf));
      } else if (tag == CONSTANT_LONG || tag == CONSTANT_DOUBLE) {
        i++;
      }
    }
    List<SqlConstant> out = new ArrayList<>();
    for (String s : seen) {
      Kind kind = classify(s);
      if (kind != null) {
        out.add(new SqlConstant(owner, s, kind));
      }
    }
    return out;
  }

  /** {@code a/b/Outer$Inner$1} becomes {@code a.b.Outer}. */
  static String ownerName(String internalName) {
    String dotted = internalName.replace('/', '.');
    int dollar = dotted.indexOf('$');
    return dollar < 0 ? dotted : dotted.substring(0, dollar);
  }

  /** Returns the kind, or null when the string is not SQL. */
  public static Kind classify(String raw) {
    String s = raw.strip();
    if (s.length() < 8) {
      return null;
    }
    boolean hole = s.indexOf(CONCAT_HOLE) >= 0;
    if (SQL_START.matcher(s).find()) {
      if (!looksLikeSqlNotProse(s)) {
        return null;
      }
      if (hole || s.contains("%s") || s.contains("%d")) {
        return Kind.TEMPLATE;
      }
      return isComplete(s) ? Kind.STATEMENT : Kind.FRAGMENT;
    }
    if (FRAGMENT_START.matcher(s).find() && looksLikeSqlNotProse(s)) {
      return hole ? Kind.TEMPLATE : Kind.FRAGMENT;
    }
    if (hole && SQL_START.matcher(s.replace(CONCAT_HOLE, ' ').strip()).find()) {
      return Kind.TEMPLATE;
    }
    return null;
  }

  /**
   * Prose such as "Select a code from the list" starts with a SQL verb. SQL in this code base is
   * written with upper-case keywords, so require the leading keyword in upper case and no sentence
   * punctuation at the end.
   */
  private static boolean looksLikeSqlNotProse(String s) {
    Matcher m = WORD.matcher(s);
    if (!m.find()) {
      return false;
    }
    String first = m.group();
    if (!first.equals(first.toUpperCase(Locale.ROOT))) {
      return false;
    }
    return !(s.endsWith(".") && !s.endsWith(".NEXTVAL") && !s.endsWith(".CURRVAL"));
  }

  /** Heuristic completeness check: balanced parentheses, required clauses, no dangling keyword. */
  static boolean isComplete(String s) {
    String u = stripLiterals(s).toUpperCase(Locale.ROOT).strip();
    if (u.endsWith(";")) {
      u = u.substring(0, u.length() - 1).strip();
    }
    if (!balanced(u)) {
      return false;
    }
    if (Pattern.compile("\\b(WHERE|AND|OR|ON|SET|FROM|BY|JOIN|IN|NOT|SELECT|VALUES|USING|THEN|ELSE|WHEN)$")
        .matcher(u).find() || u.endsWith(",") || u.endsWith("=")) {
      return false;
    }
    if (u.startsWith("SELECT") || u.startsWith("WITH")) {
      return Pattern.compile("\\bFROM\\b").matcher(u).find();
    }
    if (u.startsWith("INSERT")) {
      return Pattern.compile("^INSERT\\s+(/\\*.*?\\*/\\s*)?INTO\\b").matcher(u).find()
          && Pattern.compile("\\b(VALUES|SELECT)\\b").matcher(u).find();
    }
    if (u.startsWith("UPDATE")) {
      return Pattern.compile("\\bSET\\b").matcher(u).find();
    }
    if (u.startsWith("DELETE")) {
      return true;
    }
    if (u.startsWith("MERGE")) {
      return Pattern.compile("\\bUSING\\b").matcher(u).find()
          && Pattern.compile("\\bWHEN\\b").matcher(u).find();
    }
    return false;
  }

  private static boolean balanced(String u) {
    int depth = 0;
    for (int i = 0; i < u.length(); i++) {
      char c = u.charAt(i);
      if (c == '(') {
        depth++;
      } else if (c == ')' && --depth < 0) {
        return false;
      }
    }
    return depth == 0;
  }

  /** Blanks out quoted literals so keywords inside them do not count. */
  static String stripLiterals(String s) {
    StringBuilder b = new StringBuilder(s.length());
    boolean inQuote = false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\'') {
        inQuote = !inQuote;
        b.append('\'');
      } else {
        b.append(inQuote ? ' ' : c);
      }
    }
    return b.toString();
  }
}
