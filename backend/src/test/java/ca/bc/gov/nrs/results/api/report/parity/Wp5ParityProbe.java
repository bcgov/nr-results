package ca.bc.gov.nrs.results.api.report.parity;

import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.sf.jasperreports.engine.JRBand;
import net.sf.jasperreports.engine.JRField;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JRPrintElement;
import net.sf.jasperreports.engine.JRPrintPage;
import net.sf.jasperreports.engine.JRPrintText;
import net.sf.jasperreports.engine.JRVariable;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.design.JRDesignBand;
import net.sf.jasperreports.engine.design.JRDesignExpression;
import net.sf.jasperreports.engine.design.JRDesignField;
import net.sf.jasperreports.engine.design.JRDesignSection;
import net.sf.jasperreports.engine.design.JRDesignTextField;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.xml.JRXmlLoader;

/**
 * WP5 report parity (test code only): runs a ported JRXML's own query through JasperReports (so its parameter
 * defaults, $X{IN} and binds behave exactly as in the engine) and returns the rows, and runs the legacy procedure
 * (the reference) through a ref cursor. Rows are lists of normalised cell strings in the JRXML's field order.
 */
public final class Wp5ParityProbe {

  static final String SEP = "\u001f";

  private Wp5ParityProbe() {}

  /** Normalises one value for comparison (numbers without trailing zeros, null as "null"). */
  public static String cell(Object v) {
    if (v == null) return "null";
    if (v instanceof BigDecimal b) return b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString();
    if (v instanceof Number n) return cell(new BigDecimal(n.toString()));
    return v.toString();
  }

  /** The field names of a JRXML, in declaration order. */
  static List<String> fields(String resource) throws Exception {
    List<String> out = new ArrayList<>();
    for (JRField f : load(resource).getFields()) out.add(f.getName());
    return out;
  }

  private static JasperDesign load(String resource) throws Exception {
    try (InputStream in = Wp5ParityProbe.class.getClassLoader().getResourceAsStream(resource)) {
      if (in == null) throw new IllegalArgumentException("no " + resource);
      return JRXmlLoader.load(in);
    }
  }

  /**
   * Fills a copy of the JRXML whose layout is one text per record (every field as Object, joined), with the given
   * parameters, on the connection; returns the records.
   */
  static List<List<String>> modern(Connection c, String resource, Map<String, Object> params) throws Exception {
    JasperDesign d = load(resource);
    List<String> names = new ArrayList<>();
    for (JRField f : d.getFieldsList()) {
      ((JRDesignField) f).setValueClass(Object.class);
      names.add(f.getName());
    }
    for (net.sf.jasperreports.engine.JRGroup g : new ArrayList<>(d.getGroupsList())) d.removeGroup(g);
    for (JRVariable v : new ArrayList<>(d.getVariablesList())) {
      if (!v.isSystemDefined()) d.removeVariable(v.getName());
    }
    d.setTitle(null);
    d.setPageHeader(null);
    d.setColumnHeader(null);
    d.setColumnFooter(null);
    d.setPageFooter(null);
    d.setLastPageFooter(null);
    d.setSummary(null);
    d.setNoData(null);
    d.setBackground(null);
    d.setIgnorePagination(true);
    d.setPageWidth(2000);
    d.setColumnWidth(2000 - d.getLeftMargin() - d.getRightMargin());
    d.setColumnCount(1);
    d.setProperty("net.sf.jasperreports.print.keep.full.text", "true");
    StringBuilder expr = new StringBuilder();
    for (String n : names) {
      if (expr.length() > 0) expr.append(" + \"" + "\\u001f" + "\" + ");
      expr.append(Wp5ParityProbe.class.getName()).append(".cell($F{").append(n).append("})");
    }
    JRDesignBand band = new JRDesignBand();
    band.setHeight(10);
    JRDesignTextField tf = new JRDesignTextField();
    tf.setX(0);
    tf.setY(0);
    tf.setWidth(d.getColumnWidth());
    tf.setHeight(10);
    tf.setExpression(new JRDesignExpression(expr.toString()));
    band.addElement(tf);
    JRDesignSection detail = (JRDesignSection) d.getDetailSection();
    for (JRBand b : detail.getBandsList().toArray(new JRBand[0])) detail.removeBand(b);
    detail.addBand(band);
    JasperReport report = JasperCompileManager.compileReport(d);
    Map<String, Object> p = new HashMap<>(params);
    p.put(JRParameter.REPORT_LOCALE, Locale.CANADA);
    JasperPrint print = JasperFillManager.fillReport(report, p, c);
    List<List<String>> rows = new ArrayList<>();
    for (JRPrintPage page : print.getPages()) {
      for (JRPrintElement e : page.getElements()) {
        if (e instanceof JRPrintText t) {
          String s = t.getFullText();
          rows.add(List.of(s.split(SEP, -1)));
        }
      }
    }
    return rows;
  }

  /**
   * Runs {@code {call proc(?, a1, a2...)}} (first ? the REF CURSOR out) and returns the rows projected on
   * {@code fields} by column label.
   */
  static List<List<String>> legacy(Connection c, String proc, List<String> fields, Object... args) throws Exception {
    StringBuilder call = new StringBuilder("{call ").append(proc).append("(?");
    for (int i = 0; i < args.length; i++) call.append(", ?");
    call.append(")}");
    try (CallableStatement cs = c.prepareCall(call.toString())) {
      cs.registerOutParameter(1, -10 /* OracleTypes.CURSOR */);
      for (int i = 0; i < args.length; i++) {
        Object a = args[i];
        if (a == null) cs.setNull(i + 2, Types.VARCHAR);
        else if (a instanceof java.util.Date d) cs.setDate(i + 2, new java.sql.Date(d.getTime()));
        else cs.setObject(i + 2, a);
      }
      cs.setQueryTimeout(600);
      cs.execute();
      try (ResultSet rs = (ResultSet) cs.getObject(1)) {
        ResultSetMetaData md = rs.getMetaData();
        Map<String, Integer> idx = new LinkedHashMap<>();
        // last column with a label wins, like JRJdbcDataSource's lookup of a duplicated label is undefined;
        // the procedures here never duplicate a label that a field uses except where noted.
        for (int i = 1; i <= md.getColumnCount(); i++) idx.put(md.getColumnLabel(i).toUpperCase(Locale.ROOT), i);
        List<List<String>> rows = new ArrayList<>();
        while (rs.next()) {
          List<String> row = new ArrayList<>();
          for (String f : fields) {
            Integer i = idx.get(f.toUpperCase(Locale.ROOT));
            row.add(i == null ? "<missing>" : cell(rs.getObject(i)));
          }
          rows.add(row);
        }
        return rows;
      }
    }
  }
}
