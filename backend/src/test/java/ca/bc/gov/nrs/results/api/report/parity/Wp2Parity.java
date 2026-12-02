package ca.bc.gov.nrs.results.api.report.parity;

import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.sf.jasperreports.engine.JRDefaultScriptlet;
import net.sf.jasperreports.engine.JRField;
import net.sf.jasperreports.engine.JRResultSetDataSource;
import net.sf.jasperreports.engine.JRVariable;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.design.JRDesignScriptlet;
import net.sf.jasperreports.engine.design.JRDesignSection;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.xml.JRXmlLoader;

/**
 * WP2 parity helpers (test code only). The ported side is filled by JasperReports itself (so the
 * derived {@code *_all} parameters, {@code $X{IN}} and the binds are exactly what the engine runs): the
 * JRXML is loaded without its bands and variables and a scriptlet records every field value of every
 * record. The legacy side calls the legacy procedure (the reference) with the same values, the string
 * parameters built as the legacy JRXML built them, and reads its cursor through
 * {@link JRResultSetDataSource} with the same {@link JRField}s, so both sides yield the same Java types.
 */
final class Wp2Parity {

  private Wp2Parity() {}

  static final int ORACLE_CURSOR = -10; // oracle.jdbc.OracleTypes.CURSOR

  /** The rows a fill read, recorded by {@link Capture}. */
  private static final ThreadLocal<List<List<Object>>> ROWS = new ThreadLocal<>();
  private static final ThreadLocal<List<String>> NAMES = new ThreadLocal<>();

  /** Records the field values of each record. */
  public static class Capture extends JRDefaultScriptlet {
    @Override
    public void afterDetailEval() {
      List<Object> row = new ArrayList<>();
      for (String name : NAMES.get()) {
        row.add(fieldsMap.get(name).getValue());
      }
      ROWS.get().add(row);
    }
  }

  /** A JRXML on the classpath, compiled with no bands/variables and the capture scriptlet. */
  static JasperReport capturing(String resource) throws Exception {
    try (InputStream in = Wp2Parity.class.getClassLoader().getResourceAsStream(resource)) {
      Objects.requireNonNull(in, resource);
      JasperDesign d = JRXmlLoader.load(in);
      d.setTitle(null);
      d.setPageHeader(null);
      d.setColumnHeader(null);
      d.setColumnFooter(null);
      d.setPageFooter(null);
      d.setLastPageFooter(null);
      d.setSummary(null);
      d.setNoData(null);
      ((JRDesignSection) d.getDetailSection()).getBandsList().clear();
      for (JRVariable v : List.copyOf(d.getVariablesList())) {
        if (!v.isSystemDefined()) d.removeVariable(v.getName());
      }
      JRDesignScriptlet s = new JRDesignScriptlet();
      s.setName("wp2capture");
      s.setValueClass(Capture.class);
      d.addScriptlet(s);
      return JasperCompileManager.compileReport(d);
    }
  }

  /** The report's fields in declaration order (the order both sides use). */
  static List<JRField> fields(JasperReport report) {
    return List.of(report.getFields());
  }

  /** Fills the ported report on {@code c} with {@code params}; the recorded rows. */
  static List<List<Object>> ported(Connection c, JasperReport report, Map<String, Object> params) throws Exception {
    ROWS.set(new ArrayList<>());
    NAMES.set(fields(report).stream().map(JRField::getName).toList());
    try {
      JasperFillManager.fillReport(report, new HashMap<>(params), c);
      return ROWS.get();
    } finally {
      ROWS.remove();
      NAMES.remove();
    }
  }

  private static final Pattern PARAM = Pattern.compile("\\$P\\{(\\w+)\\}");

  /**
   * Runs a legacy JRXML's {@code {call ...}} text: each {@code $P{x}} becomes a bind of {@code values.get(x)}
   * (the cursor parameter {@code cursor} an OUT REF CURSOR), and reads the cursor with the report's fields.
   */
  static List<List<Object>> legacy(Connection c, String callText, String cursor, Map<String, Object> values,
      List<JRField> fields) throws Exception {
    Matcher m = PARAM.matcher(callText);
    StringBuilder sql = new StringBuilder();
    List<String> names = new ArrayList<>();
    while (m.find()) {
      m.appendReplacement(sql, "?");
      names.add(m.group(1));
    }
    m.appendTail(sql);
    try (CallableStatement cs = c.prepareCall(sql.toString())) {
      cs.setQueryTimeout(600);
      int out = -1;
      for (int i = 0; i < names.size(); i++) {
        String n = names.get(i);
        if (n.equals(cursor)) {
          cs.registerOutParameter(i + 1, ORACLE_CURSOR);
          out = i + 1;
          continue;
        }
        if (!values.containsKey(n)) throw new IllegalArgumentException("no legacy value for " + n);
        Object v = values.get(n);
        if (v == null) cs.setNull(i + 1, Types.VARCHAR);
        else if (v instanceof Date d) cs.setTimestamp(i + 1, new Timestamp(d.getTime()));
        else cs.setObject(i + 1, v);
      }
      cs.execute();
      List<List<Object>> rows = new ArrayList<>();
      try (ResultSet rs = (ResultSet) cs.getObject(out)) {
        JRResultSetDataSource ds = new JRResultSetDataSource(rs);
        while (ds.next()) {
          List<Object> row = new ArrayList<>();
          for (JRField f : fields) row.add(ds.getFieldValue(f));
          rows.add(row);
        }
      }
      return rows;
    } catch (SQLException ex) {
      throw new SQLException(ex.getMessage() + " in " + sql, ex);
    }
  }

  /** The legacy JRXML's {@code pm_x_string}: {@code Collection.toString()} without the brackets. */
  static String legacyString(Collection<?> c) {
    String s = c.toString();
    return s.substring(1, s.length() - 1);
  }

  static String norm(Object v) {
    if (v == null) return "";
    if (v instanceof BigDecimal b) return b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString();
    if (v instanceof Date d) return Long.toString(d.getTime());
    return v.toString();
  }

  static List<String> keys(List<List<Object>> rows) {
    List<String> out = new ArrayList<>();
    for (List<Object> r : rows) {
      StringBuilder b = new StringBuilder();
      for (Object o : r) b.append(norm(o)).append('\u0001');
      out.add(b.toString());
    }
    return out;
  }

  /** Result of one comparison. */
  record Outcome(String name, int legacyRows, int newRows, boolean sameSet, boolean sameSetStable, boolean sameOrder,
      List<String> diff) {
    @Override
    public String toString() {
      return "WP2 PARITY " + name + ": legacy=" + legacyRows + " new=" + newRows + " sameSet=" + sameSet
          + (sameSet ? "" : " sameSetWithoutViewTieColumns=" + sameSetStable)
          + " sameOrder=" + sameOrder + (diff.isEmpty() ? "" : " diff(first)=" + diff);
    }
  }

  /**
   * Columns of THE.RSLT_OPENING_POLYGON picked by {@code row_number() over (partition by opening_id, silv_base_code
   * order by atu_start_date asc nulls last)}: with several activities without a start date the pick is arbitrary and
   * changes with the plan, run to run (the legacy procedure is just as unstable).
   */
  static final java.util.regex.Pattern VIEW_TIE = java.util.regex.Pattern.compile(
      "(?i)(denudation|site_prep|planting|brushing|spacing|fertilization|pruning)_.*");

  static List<List<Object>> stable(List<JRField> fields, List<List<Object>> rows) {
    List<List<Object>> out = new ArrayList<>();
    for (List<Object> r : rows) {
      List<Object> x = new ArrayList<>(r);
      for (int i = 0; i < fields.size(); i++) {
        String n = fields.get(i).getName();
        if (VIEW_TIE.matcher(n).matches() && !n.toLowerCase(java.util.Locale.ROOT).endsWith("_count")) x.set(i, null);
      }
      out.add(x);
    }
    return out;
  }

  static Outcome compare(String name, List<JRField> fields, List<List<Object>> legacy, List<List<Object>> ported) {
    List<String> a = keys(legacy);
    List<String> b = keys(ported);
    boolean sameOrder = a.equals(b);
    List<String> sa = new ArrayList<>(a);
    List<String> sb = new ArrayList<>(b);
    sa.sort(null);
    sb.sort(null);
    boolean sameSet = sa.equals(sb);
    boolean sameSetStable = sameSet;
    if (!sameSet) {
      List<String> ta = keys(stable(fields, legacy));
      List<String> tb = keys(stable(fields, ported));
      ta.sort(null);
      tb.sort(null);
      sameSetStable = ta.equals(tb);
    }
    List<String> diff = new ArrayList<>();
    if (!sameSet) {
      List<String> onlyA = new ArrayList<>(sa);
      for (String s : sb) onlyA.remove(s);
      List<String> onlyB = new ArrayList<>(sb);
      for (String s : sa) onlyB.remove(s);
      diff.add("only legacy " + onlyA.size() + ", only new " + onlyB.size());
      if (!onlyA.isEmpty() && !onlyB.isEmpty()) {
        String[] x = onlyA.get(0).split("\u0001", -1);
        String[] y = onlyB.get(0).split("\u0001", -1);
        for (int i = 0; i < fields.size() && i < x.length && i < y.length; i++) {
          if (!x[i].equals(y[i])) diff.add(fields.get(i).getName() + ": legacy=" + x[i] + " new=" + y[i]);
        }
      } else if (!onlyA.isEmpty()) {
        diff.add("legacy row: " + onlyA.get(0).replace('\u0001', '|'));
      } else if (!onlyB.isEmpty()) {
        diff.add("new row: " + onlyB.get(0).replace('\u0001', '|'));
      }
    }
    return new Outcome(name, legacy.size(), ported.size(), sameSet, sameSetStable, sameOrder,
        diff.size() > 12 ? diff.subList(0, 12) : diff);
  }
}
