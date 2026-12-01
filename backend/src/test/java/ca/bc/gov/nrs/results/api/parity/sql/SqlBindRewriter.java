package ca.bc.gov.nrs.results.api.parity.sql;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Turns an application statement into one {@code EXPLAIN PLAN} accepts without any binding.
 * Oracle explains statements with unbound bind variables, so every Spring named parameter
 * ({@code :name}) and JDBC placeholder ({@code ?}) becomes a native bind {@code :b1, :b2, ...}.
 * Renaming avoids ORA-01745 on names that are reserved words ({@code :date}, {@code :size}).
 * Quoted literals, quoted identifiers and comments are left alone, as are {@code ::} and
 * {@code :=}. A trailing semicolon is dropped.
 */
public final class SqlBindRewriter {

  private static final Pattern NOT_EXPLAINABLE = Pattern.compile(
      "^(?:(?:LOCK|BEGIN|DECLARE|CALL|CREATE|ALTER|DROP|TRUNCATE|GRANT|REVOKE|COMMIT|ROLLBACK"
          + "|SAVEPOINT|SET\\s+TRANSACTION|EXPLAIN)\\b|\\{)",
      Pattern.CASE_INSENSITIVE);

  private SqlBindRewriter() {}

  /** Native-bind form of {@code sql}. */
  public static String toOracleBinds(String sql) {
    String s = sql.strip();
    if (s.endsWith(";")) {
      s = s.substring(0, s.length() - 1).stripTrailing();
    }
    StringBuilder out = new StringBuilder(s.length() + 16);
    int n = 0;
    int i = 0;
    while (i < s.length()) {
      char c = s.charAt(i);
      if (c == '\'' || c == '"') {
        int end = s.indexOf(c, i + 1);
        end = end < 0 ? s.length() : end + 1;
        out.append(s, i, end);
        i = end;
      } else if (c == '-' && i + 1 < s.length() && s.charAt(i + 1) == '-') {
        int end = s.indexOf('\n', i);
        end = end < 0 ? s.length() : end;
        out.append(s, i, end);
        i = end;
      } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
        int end = s.indexOf("*/", i + 2);
        end = end < 0 ? s.length() : end + 2;
        out.append(s, i, end);
        i = end;
      } else if (c == '?') {
        out.append(":b").append(++n);
        i++;
      } else if (c == ':' && i + 1 < s.length()) {
        char next = s.charAt(i + 1);
        if (next == ':' || next == '=') {
          out.append(c).append(next);
          i += 2;
        } else if (Character.isLetter(next) || next == '_') {
          int j = i + 1;
          while (j < s.length() && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) {
            j++;
          }
          out.append(":b").append(++n);
          i = j;
        } else {
          out.append(c);
          i++;
        }
      } else {
        out.append(c);
        i++;
      }
    }
    return out.toString();
  }

  /**
   * Fallback when unbound binds are rejected: every {@code :bN} produced by
   * {@link #toOracleBinds} (outside literals) becomes {@code NULL}. Weaker (NULL has no type, so
   * some type mismatches go unnoticed) but still resolves every table and column.
   */
  public static String toNullBinds(String rewritten) {
    StringBuilder out = new StringBuilder(rewritten.length());
    int i = 0;
    while (i < rewritten.length()) {
      char c = rewritten.charAt(i);
      if (c == '\'' || c == '"') {
        int end = rewritten.indexOf(c, i + 1);
        end = end < 0 ? rewritten.length() : end + 1;
        out.append(rewritten, i, end);
        i = end;
      } else if (c == ':' && i + 2 < rewritten.length() && rewritten.charAt(i + 1) == 'b'
          && Character.isDigit(rewritten.charAt(i + 2))) {
        int j = i + 2;
        while (j < rewritten.length() && Character.isDigit(rewritten.charAt(j))) {
          j++;
        }
        out.append("NULL");
        i = j;
      } else {
        out.append(c);
        i++;
      }
    }
    return out.toString();
  }

  /** True when EXPLAIN PLAN cannot take the statement (DDL, PL/SQL, LOCK TABLE, call escapes). */
  public static boolean notExplainable(String sql) {
    String s = sql.strip();
    if (NOT_EXPLAINABLE.matcher(s).find()) {
      return true;
    }
    // RETURNING ... INTO needs PL/SQL or JDBC return binds; EXPLAIN rejects it.
    return Pattern.compile("\\bRETURNING\\b[^']*\\bINTO\\b")
        .matcher(SqlConstantExtractor.stripLiterals(s).toUpperCase(Locale.ROOT)).find();
  }
}
