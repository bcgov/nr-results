package ca.bc.gov.nrs.results.api.audit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.io.ClassPathResource;

/**
 * Applies the legacy audit triggers' column rules (audit/trigger-columns.csv)
 * to a row change. Pure: no database access. Rows are column-name (upper case)
 * to value maps; numbers, strings and dates in any JDBC form are accepted.
 *
 * <p>Oracle semantics reproduced: '' is NULL; {@code NVL(x, sentinel)} converts
 * the sentinel to the column's type (so on a VARCHAR2 column NULL equals the
 * string '0'); a RAW compare ({@code :NEW != :OLD}) is false when either side
 * is NULL; day compares use YYYY-MM-DD; numbers print as Oracle's TO_CHAR.
 */
public final class AuditRules {

  static final String RESOURCE = "audit/trigger-columns.csv";

  private final Map<String, List<AuditRule>> byTableOp;
  private final DateTimeFormatter plainDateFormat;

  /**
   * @param plainDateFormat Java pattern for dates the triggers converted
   *     implicitly (only ACTIVITY_TREATMENT_UNIT.ATU_START_DATE), i.e. the
   *     legacy session's NLS_DATE_FORMAT.
   */
  public AuditRules(String plainDateFormat) {
    this(load(), plainDateFormat);
  }

  AuditRules(Map<String, List<AuditRule>> byTableOp, String plainDateFormat) {
    this.byTableOp = byTableOp;
    this.plainDateFormat = DateTimeFormatter.ofPattern(plainDateFormat, Locale.US);
  }

  public boolean isAudited(String table) {
    return byTableOp.containsKey(table + "|U");
  }

  public List<AuditRule> rules(String table, String op) {
    return byTableOp.getOrDefault(table + "|" + op, List.of());
  }

  /**
   * The (column, old, new) values the trigger would write for this change, in
   * trigger order. {@code op}: I (oldRow null), U, or D (newRow null).
   */
  public List<String[]> changes(String table, String op, Map<String, Object> oldRow, Map<String, Object> newRow) {
    List<String[]> out = new ArrayList<>();
    for (AuditRule r : rules(table, op)) {
      Object o = oldRow == null ? null : normalize(oldRow.get(r.column()));
      Object n = newRow == null ? null : normalize(newRow.get(r.column()));
      if ("U".equals(op) && !changed(r, o, n)) continue;
      String oldText = render(r.oldValue(), r, o);
      String newText = render(r.newValue(), r, n);
      if (!"U".equals(op)) {
        String tested = "OLD".equals(r.sentinel()) ? oldText : newText;
        if (tested == null) continue;
      }
      out.add(new String[] {r.column(), oldText, newText});
    }
    return out;
  }

  // ── compare ──────────────────────────────────────────────────────────

  static boolean changed(AuditRule r, Object o, Object n) {
    switch (r.compare()) {
      case "RAW":
        return o != null && n != null && !oracleEquals(o, n);
      case "NVL": {
        Object s = sentinel(r.sentinel(), r.type());
        return !oracleEquals(n != null ? n : s, o != null ? o : s);
      }
      case "DAY": {
        Object s = daySentinel(r.sentinel());
        Object nd = n == null ? s : OracleText.day((LocalDateTime) n);
        Object od = o == null ? s : OracleText.day((LocalDateTime) o);
        return !Objects.equals(nd, od);
      }
      default:
        throw new IllegalStateException("Unknown compare " + r.compare());
    }
  }

  /** The NVL sentinel converted to the column's type, as Oracle's NVL does. */
  static Object sentinel(String spec, String type) {
    int colon = spec.indexOf(':');
    String kind = colon < 0 ? spec : spec.substring(0, colon);
    String val = colon < 0 ? "" : spec.substring(colon + 1);
    switch (kind) {
      case "NUM":
        return "NUMBER".equals(type) ? new BigDecimal(val) : val;
      case "STR":
        return val;
      case "CHR254":
        // On a NUMBER column (STANDARDS_REGIME_ORG_UNIT.ORG_UNIT_NO) Oracle would
        // fail converting CHR(254); a value no real number can equal keeps the
        // compare null-safe instead (docs/migration-plan.md R18).
        return "NUMBER".equals(type) ? new Object() : "þ";
      case "DATE":
        return OracleText.dateLiteral(val);
      default:
        throw new IllegalStateException("Unknown sentinel " + spec);
    }
  }

  /**
   * Day compares NVL the YYYY-MM-DD text with the sentinel. A numeric or
   * string sentinel is compared as text; a date sentinel was implicitly
   * converted with the session NLS format, which never looks like YYYY-MM-DD,
   * so it acts as a unique marker.
   */
  private static Object daySentinel(String spec) {
    if (spec.startsWith("NUM:") || spec.startsWith("STR:")) return spec.substring(4);
    return new Object();
  }

  private static boolean oracleEquals(Object a, Object b) {
    if (a instanceof BigDecimal x && b instanceof BigDecimal y) return x.compareTo(y) == 0;
    return Objects.equals(a, b);
  }

  // ── values ───────────────────────────────────────────────────────────

  private String render(String fn, AuditRule r, Object v) {
    if (fn == null || fn.isEmpty() || v == null) return null;
    String s = switch (fn) {
      case "DATE_TRUNC_TIME" -> OracleText.dateTruncTime((LocalDateTime) v);
      case "TRIM_LONG" -> OracleText.trimLong(v.toString());
      case "PLAIN" -> plain(v);
      default -> throw new IllegalStateException("Unknown value fn " + fn);
    };
    if (s != null && s.length() > OracleText.AUDIT_VALUE_MAX) {
      // The trigger assigned this to a VARCHAR2(250) variable: ORA-06502 failed
      // the whole DML. Kept: the save fails rather than losing audit data.
      throw new AuditValueTooLongException(r.table(), r.column(), s.length());
    }
    return s;
  }

  private String plain(Object v) {
    if (v instanceof BigDecimal bd) return OracleText.number(bd);
    if (v instanceof LocalDateTime d) return d.format(plainDateFormat).toUpperCase(Locale.US);
    return v.toString();
  }

  /** JDBC values to BigDecimal / String / LocalDateTime; '' is NULL as in Oracle. */
  static Object normalize(Object v) {
    if (v == null) return null;
    if (v instanceof String s) return s.isEmpty() ? null : s;
    if (v instanceof BigDecimal) return v;
    if (v instanceof Number n) return new BigDecimal(n.toString());
    if (v instanceof Timestamp t) return t.toLocalDateTime();
    if (v instanceof java.sql.Date d) return d.toLocalDate().atStartOfDay();
    if (v instanceof LocalDate d) return d.atStartOfDay();
    if (v instanceof LocalDateTime) return v;
    if (v instanceof Boolean b) return b ? "Y" : "N";
    return v.toString();
  }

  // ── loading ──────────────────────────────────────────────────────────

  private static Map<String, List<AuditRule>> load() {
    Map<String, List<AuditRule>> map = new LinkedHashMap<>();
    try (BufferedReader in = new BufferedReader(new InputStreamReader(
        new ClassPathResource(RESOURCE).getInputStream(), StandardCharsets.UTF_8))) {
      String line;
      boolean header = true;
      while ((line = in.readLine()) != null) {
        if (line.isBlank() || line.startsWith("#")) continue;
        if (header) {
          header = false;
          continue;
        }
        String[] f = line.split(",", -1);
        AuditRule r = new AuditRule(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8]);
        map.computeIfAbsent(r.table() + "|" + r.op(), k -> new ArrayList<>()).add(r);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot load " + RESOURCE, e);
    }
    map.replaceAll((k, v) -> List.copyOf(v));
    return Map.copyOf(map);
  }
}
