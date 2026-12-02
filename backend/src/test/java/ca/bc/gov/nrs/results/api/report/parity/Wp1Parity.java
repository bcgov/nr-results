package ca.bc.gov.nrs.results.api.report.parity;

import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.xml.JRXmlLoader;

/**
 * WP1 parity helpers (test code only): runs a legacy report procedure (first argument the
 * REF CURSOR) and a ported JRXML's plain SQL with the same values, and compares the row sets.
 * The JRXML query's {@code $P{x}} become binds and {@code $X{IN, col, x}} become
 * {@code col IN (?, ...)} (or {@code 0 = 0} for an empty list), as JasperReports does.
 */
final class Wp1Parity {

  private Wp1Parity() {}

  static final int ORACLE_CURSOR = -10; // oracle.jdbc.OracleTypes.CURSOR

  /** Rows of {@code {call NAME(?, ...)}}: OUT cursor first, then {@code args}. */
  static List<Map<String, String>> legacy(Connection c, String proc, Object... args) throws SQLException {
    StringBuilder call = new StringBuilder("{call ").append(proc).append("(?");
    for (int i = 0; i < args.length; i++) call.append(", ?");
    call.append(")}");
    try (CallableStatement cs = c.prepareCall(call.toString())) {
      cs.setQueryTimeout(600);
      cs.registerOutParameter(1, ORACLE_CURSOR);
      for (int i = 0; i < args.length; i++) cs.setObject(i + 2, args[i]);
      cs.execute();
      try (ResultSet rs = (ResultSet) cs.getObject(1)) {
        return rows(rs);
      }
    }
  }

  /** The SQL of a JRXML on the classpath (reports/results/...), or of a file when the name is an absolute path. */
  static String query(String resource) throws Exception {
    try (InputStream in = resource.startsWith("/") ? java.nio.file.Files.newInputStream(java.nio.file.Path.of(resource))
        : Wp1Parity.class.getClassLoader().getResourceAsStream(resource)) {
      Objects.requireNonNull(in, resource);
      JasperDesign d = JRXmlLoader.load(in);
      return d.getQuery().getText();
    }
  }

  // as JasperReports (query chunk token separators ",;|"), the $X{} column token holds none of them
  private static final Pattern TOKENS = Pattern.compile("\\$P\\{(\\w+)\\}|\\$X\\{\\s*IN\\s*,([^,;|}]*),\\s*(\\w+)\\s*\\}");

  /** Rows of a JRXML query with {@code params}. */
  static List<Map<String, String>> jrxml(Connection c, String resource, Map<String, ?> params) throws Exception {
    String text = query(resource);
    StringBuilder sql = new StringBuilder();
    List<Object> binds = new ArrayList<>();
    Matcher m = TOKENS.matcher(text);
    int last = 0;
    while (m.find()) {
      sql.append(text, last, m.start());
      if (m.group(1) != null) {
        if (!params.containsKey(m.group(1))) throw new IllegalArgumentException("no value for $P{" + m.group(1) + "}");
        sql.append('?');
        binds.add(params.get(m.group(1)));
      } else {
        Collection<?> values = (Collection<?>) params.get(m.group(3));
        if (values == null || values.isEmpty()) {
          sql.append("0 = 0");
        } else {
          sql.append(m.group(2).trim()).append(" IN (");
          int i = 0;
          for (Object v : values) {
            sql.append(i++ == 0 ? "?" : ", ?");
            binds.add(v);
          }
          sql.append(')');
        }
      }
      last = m.end();
    }
    sql.append(text.substring(last));
    try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
      ps.setQueryTimeout(600);
      for (int i = 0; i < binds.size(); i++) {
        if (binds.get(i) == null) ps.setNull(i + 1, java.sql.Types.VARCHAR);
        else ps.setObject(i + 1, binds.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        return rows(rs);
      }
    }
  }

  static List<Map<String, String>> rows(ResultSet rs) throws SQLException {
    ResultSetMetaData md = rs.getMetaData();
    List<Map<String, String>> out = new ArrayList<>();
    while (rs.next()) {
      Map<String, String> row = new LinkedHashMap<>();
      for (int i = 1; i <= md.getColumnCount(); i++) row.put(md.getColumnLabel(i).toUpperCase(), norm(rs.getObject(i)));
      out.add(row);
    }
    return out;
  }

  static String norm(Object v) {
    if (v == null) return null;
    if (v instanceof Number n) return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
    String s = v.toString();
    if (s.matches("-?\\d+(\\.\\d+)?")) return new BigDecimal(s).stripTrailingZeros().toPlainString();
    return s;
  }

  /** Result of a comparison, printed by the test. */
  record Outcome(String name, int legacyRows, int newRows, boolean sameOrder, boolean sameSet, List<String> problems) {
    boolean pass() {
      return problems.isEmpty() && sameSet;
    }

    @Override
    public String toString() {
      return String.format("WP1 PARITY %s: legacy %d rows, new %d rows, %s%s", name, legacyRows, newRows,
          pass() ? (sameOrder ? "PASS (same order)" : "PASS (same rows, order differs within ties)") : "DIFF",
          problems.isEmpty() ? "" : " " + problems);
    }
  }

  /**
   * Compares legacy and new rows on the legacy columns (minus {@code ignore}); the new SQL must
   * return every legacy column.
   */
  static Outcome compare(String name, List<Map<String, String>> legacy, List<Map<String, String>> neu, Set<String> ignore) {
    List<String> problems = new ArrayList<>();
    List<String> cols = new ArrayList<>();
    if (!legacy.isEmpty()) {
      for (String col : legacy.get(0).keySet()) if (!ignore.contains(col)) cols.add(col);
      for (String col : cols) if (!neu.isEmpty() && !neu.get(0).containsKey(col)) problems.add("missing column " + col);
    }
    List<String> l = project(legacy, cols);
    List<String> n = project(neu, cols);
    boolean sameOrder = l.equals(n);
    List<String> ls = new ArrayList<>(l);
    List<String> ns = new ArrayList<>(n);
    ls.sort(Comparator.naturalOrder());
    ns.sort(Comparator.naturalOrder());
    boolean sameSet = ls.equals(ns);
    if (!sameSet) {
      List<String> onlyL = new ArrayList<>(ls);
      onlyL.removeAll(ns);
      List<String> onlyN = new ArrayList<>(ns);
      onlyN.removeAll(ls);
      problems.add("only legacy (" + onlyL.size() + "): " + onlyL.stream().limit(3).toList());
      problems.add("only new (" + onlyN.size() + "): " + onlyN.stream().limit(3).toList());
    }
    return new Outcome(name, legacy.size(), neu.size(), sameOrder, sameSet, problems);
  }

  private static List<String> project(List<Map<String, String>> rows, List<String> cols) {
    List<String> out = new ArrayList<>();
    for (Map<String, String> r : rows) {
      StringBuilder b = new StringBuilder();
      for (String c : cols) b.append(c).append('=').append(r.get(c)).append('|');
      out.add(b.toString());
    }
    return out;
  }
}
