package ca.bc.gov.nrs.results.api.parity.legacy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Static check of PL/SQL source for anything that would end or escape the parity transaction: {@code COMMIT},
 * {@code ROLLBACK} (other than {@code ROLLBACK TO <savepoint>}), {@code PRAGMA AUTONOMOUS_TRANSACTION}, and
 * dynamic DDL ({@code EXECUTE IMMEDIATE 'CREATE|ALTER|DROP|TRUNCATE|GRANT ...'}, which commits implicitly).
 * Comments are stripped first; string literals are blanked except where a dynamic statement is inspected.
 *
 * <p>Known cases (docs/legacy/plsql-catalog.md "Commit / transaction behaviour"): RESULTS_401_ATTACHMENTS commits
 * after its insert/update; RESULTS_601_BATCH_SCRIPT.SET_EMAIL_SENT_IND is autonomous.
 */
public final class PlsqlSafety {

  private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
  private static final Pattern LINE_COMMENT = Pattern.compile("--[^\\n]*");
  private static final Pattern STRING = Pattern.compile("'(?:[^']|'')*'");
  private static final Pattern COMMIT = Pattern.compile("\\bCOMMIT\\b(\\s+WORK)?\\s*;");
  private static final Pattern ROLLBACK = Pattern.compile("\\bROLLBACK\\b(?!\\s+TO\\b)(\\s+WORK)?\\s*;");
  private static final Pattern AUTONOMOUS = Pattern.compile("\\bPRAGMA\\s+AUTONOMOUS_TRANSACTION\\b");
  private static final Pattern DYNAMIC_DDL = Pattern.compile(
      "\\bEXECUTE\\s+IMMEDIATE\\s+'\\s*(CREATE|ALTER|DROP|TRUNCATE|GRANT|REVOKE|RENAME|COMMIT)\\b");

  private PlsqlSafety() {}

  /** Problems found in {@code source} of {@code object}, as "OBJECT line N: COMMIT" texts; empty when safe. */
  public static List<String> scan(String object, String source) {
    List<String> out = new ArrayList<>();
    if (source == null) return out;
    String noComments = stripComments(source);
    String upper = noComments.toUpperCase(Locale.ROOT);
    find(out, object, upper, DYNAMIC_DDL, "dynamic DDL (implicit commit)");
    String code = STRING.matcher(upper).replaceAll(m -> " ".repeat(m.group().length()));
    find(out, object, code, COMMIT, "COMMIT");
    find(out, object, code, ROLLBACK, "ROLLBACK");
    find(out, object, code, AUTONOMOUS, "PRAGMA AUTONOMOUS_TRANSACTION");
    return out;
  }

  /** Comments replaced by blanks of the same length (newlines kept, so line numbers stay right). */
  static String stripComments(String source) {
    String s = BLOCK_COMMENT.matcher(source).replaceAll(m -> m.group().replaceAll("[^\\n]", " "));
    return LINE_COMMENT.matcher(s).replaceAll(m -> " ".repeat(m.group().length()));
  }

  private static void find(List<String> out, String object, String text, Pattern p, String what) {
    Matcher m = p.matcher(text);
    while (m.find()) {
      int line = 1;
      for (int i = 0; i < m.start(); i++) if (text.charAt(i) == '\n') line++;
      out.add(object + " line " + line + ": " + what);
    }
  }
}
