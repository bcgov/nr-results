package ca.bc.gov.nrs.results.api.report.parity;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * WP3 parity helpers (test code only). The ported report is run through the real engine
 * ({@code ReportService.run}) on a {@link #recording recording} datasource that remembers the SQL
 * JasperReports prepared and the values it bound; that statement is then executed again to read the
 * raw rows, and compared with the rows of the legacy procedure's ref cursor called with the
 * arguments the legacy JRXML passed. Rows are compared as sorted multisets (the legacy procedures
 * have no ORDER BY) on every column, after checking both have the same column labels in the same order.
 */
final class Wp3Parity {

  private Wp3Parity() {}

  /** One prepared statement: its SQL and the parameter setter calls, in order. */
  record Captured(String sql, List<Call> binds) {}

  record Call(Method method, Object[] args) {}

  record Table(List<String> columns, List<List<Object>> rows) {}

  record Outcome(String name, int legacyRows, int newRows, boolean sameColumns, boolean sameSet, boolean sameOrder,
      boolean newContainsLegacy, String firstDifference, boolean sameWithoutActivitySlots, boolean legacyContainsNew) {
    @Override
    public String toString() {
      return "WP3 PARITY " + name + ": legacy " + legacyRows + " rows, new " + newRows + " rows, columns "
          + (sameColumns ? "same" : "DIFFERENT") + ", rows " + (sameSet ? "SAME" : "DIFFERENT")
          + (!sameSet && sameWithoutActivitySlots ? " only in RSLT_OPENING_POLYGON activity slot columns (tied"
              + " atu_start_date in the view's ROW_NUMBER, nondeterministic in legacy too); SAME on every other column" : "")
          + (sameSet ? (sameOrder ? " (same order)" : " (order differs; neither query has ORDER BY)") : "")
          + (sameSet ? "" : ", new contains legacy: " + newContainsLegacy + ", legacy contains new: " + legacyContainsNew
              + ", first difference: " + firstDifference);
    }
  }

  /** A datasource whose connections record every {@code prepareStatement} SQL and its bind calls into {@code out}. */
  static DataSource recording(DataSource real, List<Captured> out) {
    return (DataSource) Proxy.newProxyInstance(Wp3Parity.class.getClassLoader(), new Class<?>[] {DataSource.class},
        (proxy, m, args) -> {
          Object r = invoke(m, real, args);
          return m.getName().equals("getConnection") ? connection((Connection) r, out) : r;
        });
  }

  private static Connection connection(Connection real, List<Captured> out) {
    return (Connection) Proxy.newProxyInstance(Wp3Parity.class.getClassLoader(), new Class<?>[] {Connection.class},
        (proxy, m, args) -> {
          Object r = invoke(m, real, args);
          if (m.getName().equals("prepareStatement") && r instanceof PreparedStatement ps) {
            Captured c = new Captured((String) args[0], new ArrayList<>());
            out.add(c);
            return statement(ps, c);
          }
          return r;
        });
  }

  private static PreparedStatement statement(PreparedStatement real, Captured c) {
    InvocationHandler h = (proxy, m, args) -> {
      if (m.getName().startsWith("set") && args != null && args.length >= 2 && args[0] instanceof Integer) {
        c.binds().add(new Call(m, args.clone()));
      }
      return invoke(m, real, args);
    };
    return (PreparedStatement) Proxy.newProxyInstance(Wp3Parity.class.getClassLoader(),
        new Class<?>[] {PreparedStatement.class}, h);
  }

  private static Object invoke(Method m, Object target, Object[] args) throws Throwable {
    try {
      return m.invoke(target, args);
    } catch (InvocationTargetException ex) {
      throw ex.getCause();
    }
  }

  /** Executes a captured statement again (same SQL, same binds) and reads every row. */
  static Table replay(Connection c, Captured q) throws Exception {
    try (PreparedStatement ps = c.prepareStatement(q.sql())) {
      for (Call b : q.binds()) b.method().invoke(ps, b.args());
      try (ResultSet rs = ps.executeQuery()) {
        return read(rs);
      }
    }
  }

  /**
   * Calls the legacy procedure: {@code call} has {@code ?} placeholders, the first one (or the one at
   * {@code cursorIndex}) is the ref cursor; {@code args} are bound to the others in order.
   */
  static Table legacy(Connection c, String call, int cursorIndex, List<?> args) throws SQLException {
    try (CallableStatement cs = c.prepareCall(call)) {
      int i = 1;
      int a = 0;
      int total = args.size() + 1;
      for (; i <= total; i++) {
        if (i == cursorIndex) {
          cs.registerOutParameter(i, oracle.jdbc.OracleTypes.CURSOR);
        } else {
          Object v = args.get(a++);
          if (v == null) cs.setNull(i, java.sql.Types.VARCHAR);
          else cs.setObject(i, v);
        }
      }
      cs.execute();
      try (ResultSet rs = (ResultSet) cs.getObject(cursorIndex)) {
        return read(rs);
      }
    }
  }

  /**
   * Calls the legacy procedure, reads the dynamic SQL it printed with {@code dbms_output.put_line(v_sql)}
   * just before {@code OPEN ... FOR v_sql}, applies {@code fix} (a broken synonym, or a literal swapped
   * for data TEST has) and runs that SQL. Returns the procedure's error message ("no error") and the rows.
   */
  static Map.Entry<String, Table> legacyGeneratedSql(Connection c, String call, int cursorIndex, List<?> args,
      java.util.function.UnaryOperator<String> fix) throws SQLException {
    String error = "no error";
    // disable purges what earlier calls on this pooled session left in the buffer
    try (CallableStatement en = c.prepareCall("{call dbms_output.disable()}")) {
      en.execute();
    }
    try (CallableStatement en = c.prepareCall("{call dbms_output.enable(1000000)}")) {
      en.execute();
    }
    try {
      legacy(c, call, cursorIndex, args);
    } catch (SQLException ex) {
      error = ex.getMessage().split("\n")[0];
    }
    StringBuilder sql = new StringBuilder();
    try (CallableStatement get = c.prepareCall("{call dbms_output.get_line(?, ?)}")) {
      get.registerOutParameter(1, java.sql.Types.VARCHAR);
      get.registerOutParameter(2, java.sql.Types.INTEGER);
      while (true) {
        get.execute();
        if (get.getInt(2) != 0) break;
        sql.append(get.getString(1)).append('\n');
      }
    }
    String generated = sql.toString().trim();
    try (java.sql.Statement s = c.createStatement(); ResultSet rs = s.executeQuery(fix.apply(generated))) {
      return Map.entry(error, read(rs));
    }
  }

  static Table read(ResultSet rs) throws SQLException {
    ResultSetMetaData md = rs.getMetaData();
    List<String> cols = new ArrayList<>();
    for (int i = 1; i <= md.getColumnCount(); i++) cols.add(md.getColumnLabel(i).toUpperCase(java.util.Locale.ROOT));
    List<List<Object>> rows = new ArrayList<>();
    while (rs.next()) {
      List<Object> row = new ArrayList<>(cols.size());
      for (int i = 1; i <= cols.size(); i++) row.add(rs.getObject(i));
      rows.add(row);
    }
    return new Table(cols, rows);
  }

  /** The legacy JRXMLs' multi-select string: {@code Collection.toString()} without the brackets. */
  static String legacyString(Collection<?> c) {
    String s = c.toString();
    return s.substring(1, s.length() - 1);
  }

  static String norm(Object v) {
    if (v == null) return "<null>";
    if (v instanceof BigDecimal b) return b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString();
    return v.toString();
  }

  /**
   * THE.RSLT_OPENING_POLYGON ranks an opening's activities into X_1_* / X_2_* columns with
   * ROW_NUMBER() ... ORDER BY atu_start_date NULLS LAST: with tied (often NULL) start dates the two
   * slots come out in plan-dependent order, in the legacy query as well. Per row, the X_1_ and X_2_
   * groups are put in a canonical order before comparing, so every value is still compared.
   */
  /** RSLT_OPENING_POLYGON columns picked by its ROW_NUMBER over atu_start_date (not the _COUNT ones). */
  static final java.util.regex.Pattern ACTIVITY_SLOT = java.util.regex.Pattern.compile(
      "^(DENUDATION|SITE_PREP|PLANTING|BRUSHING|SPACING|FERTILIZATION|PRUNING)_(?!COUNT$).+");

  private static List<String> keysWithoutSlots(Table t) {
    List<String> out = new ArrayList<>();
    for (List<Object> r : t.rows()) {
      StringBuilder b = new StringBuilder();
      for (int i = 0; i < r.size(); i++) {
        if (!ACTIVITY_SLOT.matcher(t.columns().get(i)).matches()) b.append(norm(r.get(i))).append('\u0001');
      }
      out.add(b.toString());
    }
    out.sort(null);
    return out;
  }

  private static List<String> keys(Table t) {
    List<int[]> pairs = new ArrayList<>(); // [index of X_1_y, index of X_2_y], grouped by X
    List<String> groups = new ArrayList<>();
    for (int i = 0; i < t.columns().size(); i++) {
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+)_1_(.+)$").matcher(t.columns().get(i));
      if (m.matches()) {
        int j = t.columns().indexOf(m.group(1) + "_2_" + m.group(2));
        if (j >= 0) { pairs.add(new int[] {i, j}); groups.add(m.group(1)); }
      }
    }
    List<String> out = new ArrayList<>(t.rows().size());
    for (List<Object> r : t.rows()) {
      String[] v = new String[r.size()];
      for (int i = 0; i < v.length; i++) v[i] = norm(r.get(i));
      for (String g : new java.util.LinkedHashSet<>(groups)) {
        StringBuilder a = new StringBuilder();
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < pairs.size(); k++) {
          if (groups.get(k).equals(g)) { a.append(v[pairs.get(k)[0]]).append('|'); b.append(v[pairs.get(k)[1]]).append('|'); }
        }
        if (a.toString().compareTo(b.toString()) > 0) {
          for (int k = 0; k < pairs.size(); k++) {
            if (groups.get(k).equals(g)) {
              String x = v[pairs.get(k)[0]];
              v[pairs.get(k)[0]] = v[pairs.get(k)[1]];
              v[pairs.get(k)[1]] = x;
            }
          }
        }
      }
      out.add(String.join("\u0001", v) + '\u0001');
    }
    return out;
  }

  static Outcome compare(String name, Table legacy, Table neu) {
    boolean sameCols = legacy.columns().equals(neu.columns());
    List<String> a = keys(legacy);
    List<String> b = keys(neu);
    boolean sameOrder = a.equals(b);
    List<String> sa = new ArrayList<>(a);
    List<String> sb = new ArrayList<>(b);
    sa.sort(null);
    sb.sort(null);
    boolean sameSet = sa.equals(sb);
    String diff = null;
    if (!sameCols) {
      diff = "columns legacy " + legacy.columns() + " vs new " + neu.columns();
    } else if (!sameSet) {
      List<String> onlyLegacy = new ArrayList<>(sa);
      for (String k : sb) onlyLegacy.remove(k);
      List<String> onlyNew = new ArrayList<>(sb);
      for (String k : sa) onlyNew.remove(k);
      diff = "only legacy " + onlyLegacy.size() + "; only new " + onlyNew.size();
      if (!onlyLegacy.isEmpty() && !onlyNew.isEmpty()) {
        // the closest new row to the first legacy-only row, and the columns that differ
        String[] l = onlyLegacy.get(0).split("\u0001", -1);
        String[] best = null;
        int bestSame = -1;
        for (String k : onlyNew) {
          String[] n = k.split("\u0001", -1);
          int same = 0;
          for (int i = 0; i < Math.min(l.length, n.length); i++) if (l[i].equals(n[i])) same++;
          if (same > bestSame) { bestSame = same; best = n; }
        }
        StringBuilder cols = new StringBuilder();
        for (int i = 0; i < Math.min(l.length, best.length) && i < legacy.columns().size(); i++) {
          if (!l[i].equals(best[i])) cols.append(' ').append(legacy.columns().get(i)).append(" legacy=[").append(l[i])
              .append("] new=[").append(best[i]).append(']');
        }
        diff += "; closest pair differs in:" + cols;
      }
    }
    // containment on the columns outside the nondeterministic activity slots
    boolean contains = sameCols && containsAll(keysWithoutSlots(neu), keysWithoutSlots(legacy));
    boolean sameNoSlots = sameCols && keysWithoutSlots(legacy).equals(keysWithoutSlots(neu));
    return new Outcome(name, legacy.rows().size(), neu.rows().size(), sameCols, sameCols && sameSet, sameOrder,
        contains, Objects.toString(diff, ""), sameNoSlots,
        sameCols && containsAll(keysWithoutSlots(legacy), keysWithoutSlots(neu)));
  }

  private static boolean containsAll(List<String> big, List<String> small) {
    List<String> rest = new ArrayList<>(big);
    for (String k : small) {
      if (!rest.remove(k)) return false;
    }
    return true;
  }
}
