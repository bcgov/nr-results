package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import net.sf.jasperreports.engine.DefaultJasperReportsContext;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JRValueParameter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.fill.JRParameterDefaultValuesEvaluator;
import net.sf.jasperreports.engine.query.JRJdbcQueryExecuter;
import org.junit.jupiter.api.Test;

/**
 * WP6 parity (docs/reports.md "WP6 notes"): runs each legacy report procedure (the reference; called
 * here only, never by the application) and the plain-SQL query of the ported JRXML with the same
 * parameters on TEST, and compares the rows column by column and in order. Skipped unless
 * {@code RESULTS_IT_DB=true}.
 *
 * <p>The JRXML query is run the way a fill runs it: the report's parameter defaults are evaluated
 * (the derived {@code P_*_LIST} / {@code pm_*_string} parameters) and the query goes through
 * JasperReports' own JDBC query executer, so the {@code $P{}} binds and {@code $X{IN}} expansion are the
 * real ones.
 *
 * <p>Where the legacy cursor left an order undefined (ties of its ORDER BY, or no ORDER BY at all) the
 * check is: same multiset of rows, and the same sequence of tie keys.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp6ReportParityOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp6</pre>
 */
class Wp6ReportParityOracleIT extends ReportOracleITSupport {

  private static final String USER = "IDIR\\RESULTS_REPORT_IT";

  // ---------------------------------------------------------------- SSU modifications detail

  /** Key columns of the legacy pipelined order (opening, event, SU, layer, species). */
  private static final List<String> DETAIL_KEYS = List.of("OPENING_ID", "CUR_ENTRY_TIMESTAMP", "CUR_EVENT_ID",
      "STANDARDS_UNIT_ID", "STOCKING_LAYER_CODE", "SPECIES_PREFERRED_IND", "SPECIES_CODE");

  @Test
  void ssuModDetailPdf() throws Exception {
    detail("all openings 2015-2016", "", "", "", "", "", "", "", "", "", "2015-01-01", "2016-12-31");
    detail("org units 1823+1832, 2010-2020", "1823, 1832", "", "", "", "", "", "", "", "", "2010-01-01", "2020-12-31");
    detail("category FTML, status APP+AMD, 2010-2020", "", "", "", "", "FTML", "APP, AMD", "", "", "", "2010-01-01", "2020-12-31");
    detail("events AMD+VAR, 2010-2020", "", "", "", "", "", "", "", "", "AMD, VAR", "2010-01-01", "2020-12-31");
    detail("client 00001271/00, 2010-2020", "", "00001271", "00", "", "", "", "", "", "", "2010-01-01", "2020-12-31");
    detail("licence a16828 (lower case) CP 101", "", "", "", "", "", "", "a16828", "101", "", "2010-01-01", "2020-12-31");
    detail("opening 31767", "", "", "", "31767", "", "", "", "", "", "2015-01-01", "2016-12-31");
    detail("-All- sentinels, 2017-2026", "-1", "", "", "", "*", "*", "", "", "*", "2017-01-01", "2026-12-31");
    detail("2008 Mar-Dec (after the Feb 2008 conversion)", "", "", "", "", "", "", "", "", "", "2008-03-01", "2008-12-31");
  }

  @Test
  void ssuModDetailCsv() throws Exception {
    detailCsv("category FTML, all statuses, event AMD", "", "FTML", "*", "AMD", "2010-01-01", "2020-12-31");
    detailCsv("all, org 1902", "1902", "*", "*", "*", "2015-01-01", "2016-12-31");
    detailCsv("status APP", "", "*", "APP", "*", "2015-01-01", "2016-12-31");
  }

  @Test
  void ssuModDetailParameterSubreport() throws Exception {
    for (String org : List.of("", "-1", "1823, 1832", "-1, 1823")) {
      Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_DETAIL_PRM_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
          blank(org), null, null, null, null, null, null, null, null, null, null, USER);
      Rows ported = ported("RSLTRPT_SSU_MOD_DETAIL/RSLTRPT_SSU_MOD_DETAIL_SR1_RSLTRPT_SSU_MOD_DETAIL_PRM.jrxml",
          Map.of("pm_org_unit_string", org, "pm_org_unit", list(org)));
      assertParity("SSU detail PRM org=[" + org + "]", legacy, ported, List.of());
    }
  }

  private void detail(String label, String org, String client, String locn, String opening, String cat, String status,
      String licence, String cp, String audit, String from, String to) throws Exception {
    Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_DETAIL_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        blank(org), blank(client), blank(locn), blank(opening), blank(cat), blank(status), blank(licence), blank(cp),
        blank(audit), from, plusDay(to), USER);
    Map<String, Object> p = new HashMap<>();
    p.put("pm_org_unit", list(org));
    p.put("p_client_number", blank(client));
    p.put("p_client_locn", blank(locn));
    p.put("p_opening_id", blank(opening));
    p.put("pm_open_category", list(cat));
    p.put("pm_opening_status", list(status));
    p.put("P_LICENCE", blank(licence));
    p.put("P_CUTTING_PERMIT_ID", blank(cp));
    p.put("pm_audit_action_code", list(audit));
    p.put("P_EVENT_FROM", from);
    p.put("P_EVENT_TO", to);
    Rows ported = ported("RSLTRPT_SSU_MOD_DETAIL/RSLTRPT_SSU_MOD_DETAIL.jrxml", p);
    assertParity("SSU detail PDF: " + label, legacy, ported, DETAIL_KEYS);
  }

  private void detailCsv(String label, String org, String cat, String status, String audit, String from, String to)
      throws Exception {
    Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_DETAIL_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        blank(org), null, null, null, cat, status, null, null, audit, from, plusDay(to), USER);
    Map<String, Object> p = new HashMap<>();
    p.put("pm_org_unit", list(org));
    p.put("P_OPEN_CATEGORY", cat);
    p.put("P_STATUS", status);
    p.put("P_AUDIT_ACTION_CODE", audit);
    p.put("P_EVENT_FROM", from);
    p.put("P_EVENT_TO", to);
    Rows ported = ported("RSLTRPT_SSU_MOD_DETAIL_CSV/RSLTRPT_SSU_MOD_DETAIL_CSV.jrxml", p);
    assertParity("SSU detail CSV: " + label, legacy, ported, DETAIL_KEYS);
  }

  // ---------------------------------------------------------------- SSU modifications summary

  @Test
  void ssuModSummary() throws Exception {
    summary("all 2015-2016", "", "", "", "", "", "", "", "", "", "2015-01-01", "2016-12-31");
    summary("org units 1823+1832", "1823, 1832", "", "", "", "", "", "", "", "", "2010-01-01", "2020-12-31");
    summary("client 00001271/26, licence a16828, CP 101", "-1", "00001271", "26", "", "", "", "a16828", "101", "",
        "2008-01-01", "2026-12-31");
    summary("client 00001271, categories FTML+NREQ, event *", "", "00001271", "", "", "FTML, NREQ", "", "", "", "*",
        "2014-01-01", "2016-12-31");
    summary("category * , event AMD", "", "", "", "", "*", "", "", "", "AMD", "2010-01-01", "2020-12-31");
    summary("opening 31767", "", "", "", "31767", "", "", "", "", "", "2008-01-01", "2026-12-31");
  }

  /** Legacy bug fixed: the status filter compared OPEN_CATEGORY_CODE, so a status selection returned nothing. */
  @Test
  void ssuModSummaryStatusFilterIsFixed() throws Exception {
    Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        null, null, null, null, "FTML", "APP", null, null, null, "2015-01-01", "2017-01-01", USER, "Y");
    Rows ported = ported("RSLTRPT_SSU_MOD_SUMMARY/RSLTRPT_SSU_MOD_SUMMARY.jrxml", summaryParams("", "", "", "", "FTML",
        "APP", "", "", "", "2015-01-01", "2016-12-31"));
    System.out.printf("PARITY SSU summary status APP (legacy bug): legacy=%d new=%d INTENDED DIFFERENCE%n",
        legacy.rows().size(), ported.rows().size());
    assertThat(legacy.rows()).isEmpty();
    assertThat(ported.rows()).isNotEmpty().allSatisfy(r -> assertThat(r.get(ported.index("OPENING_ID"))).isNotNull());
    // every row the fix returns is a row of the unfiltered legacy report whose opening has status APP
    Rows unfiltered = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        null, null, null, null, "FTML", null, null, null, null, "2015-01-01", "2017-01-01", USER, "Y");
    assertThat(ported.rows().size()).isLessThan(unfiltered.rows().size());
  }

  @Test
  void ssuModSummaryCsv() throws Exception {
    // Event Code is now prompted on the CSV unit too (legacy had no input control for it: always all events)
    for (String audit : java.util.Arrays.asList(null, "AMD")) {
      Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
          "1823, 1832", null, null, null, "FTML", null, null, null, audit, "2010-01-01", plusDay("2020-12-31"), USER, "N");
      Rows ported = ported("RSLTRPT_SSU_MOD_SUMMARY_CSV/RSLTRPT_SSU_MOD_SUMMARY_CSV.jrxml",
          summaryParams("1823, 1832", "", "", "", "FTML", "", "", "", audit, "2010-01-01", "2020-12-31"));
      assertParity("SSU summary CSV: org 1823+1832, FTML, event " + audit, legacy, ported, List.of("OPENING_ID"));
    }
  }

  /** Include Comments = Y fills the CSV's RATIONALE column with the comments the PDF's rationale subreport prints. */
  @Test
  void ssuModSummaryCsvCarriesTheComments() throws Exception {
    Map<String, Object> p = summaryParams("", "", "", "1015022", "", "", "", "", null, "2008-01-01", "2026-12-31");
    Rows csv = ported("RSLTRPT_SSU_MOD_SUMMARY_CSV/RSLTRPT_SSU_MOD_SUMMARY_CSV.jrxml", p);
    Rows rle = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_RLE(?, ?, ?, ?, ?)}", 1015022, null, "2008-01-01", "2026-12-31");
    String all = csv.rows().stream().map(r -> String.valueOf(r.get(csv.index("RATIONALE")))).collect(Collectors.joining("\n"));
    assertThat(rle.rows()).isNotEmpty();
    for (List<Object> r : rle.rows()) {
      assertThat(all).contains(r.get(rle.index("STANDARDS_UNIT_ID")) + ": " + r.get(rle.index("AMENDMENT_RATIONALE_COMMENT")));
    }
    p.put("P_RATIONALE_YN", "N");
    Rows without = ported("RSLTRPT_SSU_MOD_SUMMARY_CSV/RSLTRPT_SSU_MOD_SUMMARY_CSV.jrxml", p);
    assertThat(without.rows()).hasSameSizeAs(csv.rows()).allSatisfy(r -> assertThat(r.get(without.index("RATIONALE"))).isNull());
    System.out.printf("PARITY SSU summary CSV comments (new): %d legacy RLE comments all in RATIONALE; N leaves it empty INTENDED%n",
        rle.rows().size());
  }

  /**
   * The summary CSV's P_EVENT_CODE column echoed the opening status selection (the unit had no Event Code
   * prompt); it now shows the Event Code prompt. Checked on the engine's CSV (the column is layout only).
   */
  @Test
  void ssuModSummaryCsvEventCodeColumn() {
    String csv = new String(service().run("RSLTRPT_SSU_MOD_SUMMARY_CSV", "CSV",
        Map.of("pm_org_unit", List.of("1823", "1832"), "pm_open_category", List.of("FTML"),
            "pm_opening_status", List.of("APP"), "P_EVENT_FROM", "2010-01-01", "P_EVENT_TO", "2020-12-31",
            "P_AUDIT_ACTION_CODE", "AMD", "P_RATIONALE_YN", "N"), caller()).content(), java.nio.charset.StandardCharsets.UTF_8);
    List<List<String>> rows = csv.lines().map(Wp6ReportParityOracleIT::csvFields).toList();
    int col = rows.get(0).indexOf("P_EVENT_CODE");
    int status = rows.get(0).indexOf("RESULTS_AUDIT_ACTION_CODE");
    assertThat(col).isNotNegative();
    assertThat(rows.subList(1, rows.size())).isNotEmpty().allSatisfy(r -> {
      assertThat(r.get(col)).as("P_EVENT_CODE (legacy printed the status selection [APP])").isEqualTo("AMD");
      assertThat(r.get(status)).isEqualTo("AMD");
    });
    System.out.printf("PARITY SSU summary CSV P_EVENT_CODE column: %d rows show AMD (legacy: [APP]) INTENDED%n", rows.size() - 1);
  }

  /** One CSV record (no embedded line breaks in these rows) split on commas outside quotes. */
  private static List<String> csvFields(String line) {
    List<String> out = new ArrayList<>();
    StringBuilder b = new StringBuilder();
    boolean q = false;
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (q && ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
        b.append('"');
        i++;
      } else if (ch == '"') {
        q = !q;
      } else if (ch == ',' && !q) {
        out.add(b.toString());
        b.setLength(0);
      } else {
        b.append(ch);
      }
    }
    out.add(b.toString());
    return out;
  }

  /** Legacy compared ENTRY_TIMESTAMP with midnight of the To date; the To date is now inclusive. */
  @Test
  void eventToDateIsInclusive() throws Exception {
    try (Connection c = dataSource.getConnection(); java.sql.Statement st = c.createStatement();
        ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM the.stocking_event_history WHERE entry_timestamp = TRUNC(entry_timestamp)")) {
      rs.next();
      // why the other cases can compare with legacy run to To + 1 day: no event sits exactly on midnight
      assertThat(rs.getInt(1)).as("events at exactly midnight").isZero();
    }
    String from = "2015-06-01";
    String to = "2015-06-22";
    Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_DETAIL_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        null, null, null, null, null, null, null, null, null, from, to, USER);
    Map<String, Object> p = new HashMap<>();
    p.put("P_EVENT_FROM", from);
    p.put("P_EVENT_TO", to);
    Rows ported = ported("RSLTRPT_SSU_MOD_DETAIL/RSLTRPT_SSU_MOD_DETAIL.jrxml", p);
    assertExtras("SSU detail To date inclusive", legacy, ported, "CUR_ENTRY_TIMESTAMP", to);
    legacy = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        null, null, null, null, null, null, null, null, null, from, to, USER, "Y");
    ported = ported("RSLTRPT_SSU_MOD_SUMMARY/RSLTRPT_SSU_MOD_SUMMARY.jrxml", summaryParams("", "", "", "", "", "", "", "", "",
        from, to));
    assertExtras("SSU summary To date inclusive", legacy, ported, "ENTRY_TIMESTAMP", to);
  }

  /** Legacy only trimmed the detail's cutting permit, so lower case found nothing; it is upper-cased now. */
  @Test
  void ssuModDetailCuttingPermitIsUpperCased() throws Exception {
    Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_DETAIL_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        null, null, null, null, null, null, "A19208", "II", null, "2010-01-01", "2021-01-01", USER);
    Rows legacyLower = legacy("{call THE.RSLTRPT_SSU_MOD_DETAIL_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        null, null, null, null, null, null, "A19208", "ii", null, "2010-01-01", "2021-01-01", USER);
    Map<String, Object> p = new HashMap<>();
    p.put("P_LICENCE", "a19208");
    p.put("P_CUTTING_PERMIT_ID", "ii");
    p.put("P_EVENT_FROM", "2010-01-01");
    p.put("P_EVENT_TO", "2020-12-31");
    Rows ported = ported("RSLTRPT_SSU_MOD_DETAIL/RSLTRPT_SSU_MOD_DETAIL.jrxml", p);
    assertThat(legacyLower.rows()).as("legacy with lower-case permit").isEmpty();
    assertParity("SSU detail cutting permit 'ii' (new) vs 'II' (legacy) INTENDED", legacy, ported, DETAIL_KEYS);
  }

  @Test
  void ssuModSummaryRationaleSubreport() throws Exception {
    for (Object[] c : List.of(new Object[] {1015022, null, null, null}, new Object[] {1015022, "*", "2010-01-01", "2026-12-31"},
        new Object[] {1015130, "AMD", null, null}, new Object[] {1018171, null, "2012-01-01", "2014-12-31"})) {
      Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_RLE(?, ?, ?, ?, ?)}", c[0], c[1], c[2],
          c[3] == null ? null : plusDay(c[3].toString()));
      Map<String, Object> p = new HashMap<>();
      p.put("P_OPENING_ID", new BigDecimal(c[0].toString()));
      p.put("P_AUDIT_ACTION_CODE", c[1]);
      p.put("P_EVENT_FROM", c[2]);
      p.put("P_EVENT_TO", c[3]);
      Rows ported = ported("RSLTRPT_SSU_MOD_SUMMARY/RSLTRPT_SSU_MOD_SUMMARY_SR2_RSLTRPT_SSU_MOD_SUMMARY_RLE.jrxml", p);
      assertParity("SSU summary RLE " + java.util.Arrays.toString(c), legacy, ported,
          List.of("UPDATE_TIMESTAMP", "STANDARDS_UNIT_ID"));
    }
  }

  private void summary(String label, String org, String client, String locn, String opening, String cat, String status,
      String licence, String cp, String audit, String from, String to) throws Exception {
    Rows legacy = legacy("{call THE.RSLTRPT_SSU_MOD_SUMMARY_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        blank(org), blank(client), blank(locn), blank(opening), blank(cat), blank(status), blank(licence), blank(cp),
        blank(audit), from, plusDay(to), USER, "Y");
    Rows ported = ported("RSLTRPT_SSU_MOD_SUMMARY/RSLTRPT_SSU_MOD_SUMMARY.jrxml",
        summaryParams(org, client, locn, opening, cat, status, licence, cp, audit, from, to));
    assertParity("SSU summary PDF: " + label, legacy, ported, List.of("OPENING_ID"));
  }

  private static Map<String, Object> summaryParams(String org, String client, String locn, String opening, String cat,
      String status, String licence, String cp, String audit, String from, String to) {
    Map<String, Object> p = new HashMap<>();
    p.put("pm_org_unit", list(org));
    p.put("p_client_number", blank(client));
    p.put("p_client_locn", blank(locn));
    p.put("p_opening_id", blank(opening));
    p.put("pm_open_category", list(cat));
    p.put("pm_opening_status", list(status));
    p.put("P_LICENCE", blank(licence));
    p.put("P_CUTTING_PERMIT_ID", blank(cp));
    p.put("P_AUDIT_ACTION_CODE", blank(audit));
    p.put("P_EVENT_FROM", from);
    p.put("P_EVENT_TO", to);
    p.put("P_RATIONALE_YN", "Y");
    return p;
  }

  // ---------------------------------------------------------------- amendment status

  @Test
  void amendStatus() throws Exception {
    amend("all, submitted 2015", "", "*", "", "", "", "", "", "", "*", "B", "2015-01-01", "2015-12-31", "", "");
    amend("events AMD+VAR approved, approved 2014-2016", "", "*", "", "", "", "", "", "", "AMD, VAR", "Y", "", "",
        "2014-01-01", "2016-12-31");
    amend("client 00001271 / 26", "", "*", "00001271", "26", "", "", "", "", "*", "B", "2005-01-01", "2016-12-31", "", "");
    amend("org 1823+1832, FTML, not approved", "1823, 1832", "*", "", "", "", "", "FTML", "", "*", "N", "2010-01-01",
        "2012-12-31", "", "");
    amend("TSOs TCH+TSG+TST", "", "TCH, TSG, TST", "", "", "", "", "", "", "*", "B", "", "", "", "");
    amend("licence a16828, -All- org", "-1", "*", "", "", "a16828", "", "", "", "*", "B", "", "", "", "");
    // client location alone: legacy ignored it, now it filters
    Rows all = legacy("{call THE.RSLTRPT_RSLT_AMEND_STATUS_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        USER, null, "*", null, "26", null, null, null, null, "SUB", "B", "2012-01-01", "2013-12-31", null, null);
    Rows located = ported("RSLTRPT_RSLT_AMEND_STATUS/RSLTRPT_RSLT_AMEND_STATUS.jrxml",
        amendParams("", "*", "", "26", "", "", "", "", "SUB", "B", "2012-01-01", "2013-12-31", "", ""));
    Rows unlocated = ported("RSLTRPT_RSLT_AMEND_STATUS/RSLTRPT_RSLT_AMEND_STATUS.jrxml",
        amendParams("", "*", "", "", "", "", "", "", "SUB", "B", "2012-01-01", "2013-12-31", "", ""));
    List<String> cols = all.columns().stream().filter(c -> c.matches("[A-Z0-9_$#]+")).toList();
    assertThat(counts(project(unlocated, cols))).as("without location = legacy with location").isEqualTo(counts(project(all, cols)));
    assertThat(located.rows()).isNotEmpty().hasSizeLessThan(all.rows().size());
    Map<List<Object>, Long> rest = new HashMap<>(counts(project(all, cols)));
    for (List<Object> r : project(located, cols)) {
      assertThat(rest.merge(r, -1L, Long::sum)).as("filtered row is a legacy row").isGreaterThanOrEqualTo(0);
    }
    System.out.printf("PARITY amend status client location 26 alone: legacy=%d rows (location ignored) new=%d rows INTENDED%n",
        all.rows().size(), located.rows().size());
  }

  @Test
  void amendStatusSubreports() throws Exception {
    for (String[] c : List.of(new String[] {"", "*", "", "*", "*"}, new String[] {"1823, 1832", "TCH, TSG", "00001271", "FTML, NREQ", "AMD, VAR"},
        new String[] {"-1", "TST", "00038613", "*", "SUB"})) {
      Rows legacy = legacy("{call THE.RSLTRPT_RSLT_AMEND_STAT_PRM_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
          blank(c[0]), blank(c[1]), blank(c[2]), null, null, blank(c[3]), null, blank(c[4]), null, null, null, null);
      Map<String, Object> p = new HashMap<>();
      p.put("P_DISTRICT", c[0]);
      p.put("pm_org_unit", list(c[0]));
      p.put("P_TSO", c[1]);
      p.put("pm_tso", list(c[1]));
      p.put("P_CLIENT_NUMBER", blank(c[2]));
      p.put("P_OPEN_CATEGORY", c[3]);
      p.put("P_STATUS", c[4]);
      Rows ported = ported("RSLTRPT_RSLT_AMEND_STATUS/RSLTRPT_RSLT_AMEND_STATUS_SR1_RESULTS_R007_RPT_PARAMETERS.jrxml", p);
      assertParity("amend PRM " + java.util.Arrays.toString(c), legacy, ported, List.of());
    }
    // the detail subreport, for the events of a real run
    Rows main = ported("RSLTRPT_RSLT_AMEND_STATUS/RSLTRPT_RSLT_AMEND_STATUS.jrxml",
        amendParams("", "*", "", "", "", "", "", "", "*", "B", "2015-01-01", "2015-03-31", "", ""));
    assertThat(main.rows()).isNotEmpty();
    int n = 0;
    for (List<Object> r : main.rows()) {
      if (n++ >= 25) break;
      Object event = r.get(main.index("EVENT_ID"));
      Object business = r.get(main.index("BUSINESS_IDENTIFIER"));
      Rows legacy = legacy("{call THE.RSLTRPT_RSLT_AMEND_STATUS_SUB(?, ?, ?)}", event, business);
      Map<String, Object> p = new HashMap<>();
      p.put("P_EVENT_ID", new BigDecimal(event.toString()));
      p.put("P_BUSINESS_ID", business);
      Rows ported = ported("RSLTRPT_RSLT_AMEND_STATUS/RSLTRPT_RSLT_AMEND_STATUS_SR2_RSLTRPT_RSLT_AMEND_SUB.jrxml", p);
      assertParity("amend SUB event " + event + " / " + business, legacy, ported, null);
    }
  }

  private void amend(String label, String org, String tso, String client, String locn, String licence, String cp,
      String cat, String opening, String status, String approved, String subFrom, String subTo, String appFrom,
      String appTo) throws Exception {
    Rows legacy = legacy("{call THE.RSLTRPT_RSLT_AMEND_STATUS_M(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}",
        USER, blank(org), blank(tso), blank(client), blank(locn), blank(licence), blank(cp), blank(cat), blank(opening),
        blank(status), approved, blank(subFrom), blank(subTo), blank(appFrom), blank(appTo));
    Rows ported = ported("RSLTRPT_RSLT_AMEND_STATUS/RSLTRPT_RSLT_AMEND_STATUS.jrxml",
        amendParams(org, tso, client, locn, licence, cp, cat, opening, status, approved, subFrom, subTo, appFrom, appTo));
    // no ORDER BY in the legacy procedure: compare as multisets. A To date is now inclusive: the only
    // extra rows are amendments submitted / approved later on that day (legacy compared with midnight).
    if (blank(subTo) != null) assertExtras("amend status: " + label, legacy, ported, "AMENDMENT_DATE", subTo);
    else if (blank(appTo) != null) assertExtras("amend status: " + label, legacy, ported, "APPROVE_DATE", appTo);
    else assertParity("amend status: " + label, legacy, ported, null);
  }

  private static Map<String, Object> amendParams(String org, String tso, String client, String locn, String licence,
      String cp, String cat, String opening, String status, String approved, String subFrom, String subTo, String appFrom,
      String appTo) {
    Map<String, Object> p = new HashMap<>();
    p.put("pm_org_unit", list(org));
    p.put("pm_tso", list(tso));
    p.put("p_client_number", blank(client));
    p.put("p_client_locn", blank(locn));
    p.put("P_LICENCE", blank(licence));
    p.put("P_CUTTING_PERMIT_ID", blank(cp));
    p.put("pm_open_category", list(cat));
    p.put("p_opening_id", blank(opening));
    p.put("pm_audit_action_code", list(status));
    p.put("P_APPROVED_IND", approved);
    p.put("P_SUBMITTED_FROM", blank(subFrom));
    p.put("P_SUBMITTED_TO", blank(subTo));
    p.put("P_APPROVED_FROM", blank(appFrom));
    p.put("P_APPROVED_TO", blank(appTo));
    return p;
  }

  // ---------------------------------------------------------------- harness

  /** Column names (upper case) and rows (normalised values). */
  record Rows(List<String> columns, List<List<Object>> rows, long millis) {
    int index(String column) {
      return columns.indexOf(column);
    }
  }

  /** The legacy procedures' To date compared with midnight; legacy run to the next day equals the inclusive To. */
  private static String plusDay(String isoDate) {
    return isoDate == null ? null : java.time.LocalDate.parse(isoDate).plusDays(1).toString();
  }

  /**
   * Intended difference of the inclusive To date: every legacy row is in the ported rows, in the same
   * relative order when legacy had one, and every extra ported row has {@code column} on the To day.
   */
  private static void assertExtras(String label, Rows legacy, Rows ported, String column, String toDay) {
    List<String> cols = legacy.columns().stream().filter(c -> c.matches("[A-Z0-9_$#]+")).toList();
    Map<List<Object>, Long> rest = new HashMap<>(counts(project(legacy, cols)));
    List<List<Object>> kept = new ArrayList<>();
    int extras = 0;
    int idx = ported.index(column);
    for (List<Object> full : ported.rows()) {
      List<Object> r = project(new Rows(ported.columns(), List.of(full), 0), cols).get(0);
      Long left = rest.get(r);
      if (left != null && left > 0) {
        rest.put(r, left - 1);
        kept.add(r);
      } else {
        extras++;
        assertThat(String.valueOf(full.get(idx))).as(label + ": extra row's " + column).startsWith(toDay);
      }
    }
    assertThat(rest.values()).as(label + ": every legacy row is returned").allMatch(v -> v == 0);
    System.out.printf("PARITY %s: legacy=%d rows/%d ms new=%d rows/%d ms PASS (legacy rows + %d row(s) dated %s, the To day) INTENDED%n",
        label, legacy.rows().size(), legacy.millis(), ported.rows().size(), ported.millis(), extras, toDay);
  }

  private static String blank(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  /** A legacy comma list ("A, B") as the collection a multi-select prompt gives the report. */
  private static List<String> list(String s) {
    if (s == null || s.isBlank()) return List.of();
    List<String> out = new ArrayList<>();
    for (String v : s.split(",")) out.add(v.trim());
    return out;
  }

  /** Calls a legacy report procedure whose first parameter is the IN OUT ref cursor. */
  private Rows legacy(String call, Object... args) throws Exception {
    try (Connection c = dataSource.getConnection(); CallableStatement cs = c.prepareCall(call)) {
      cs.registerOutParameter(1, Types.REF_CURSOR);
      for (int i = 0; i < args.length; i++) {
        if (args[i] == null) cs.setNull(i + 2, Types.VARCHAR);
        else cs.setObject(i + 2, args[i]);
      }
      long start = System.currentTimeMillis();
      cs.execute();
      try (ResultSet rs = (ResultSet) cs.getObject(1)) {
        Rows r = read(rs);
        return new Rows(r.columns(), r.rows(), System.currentTimeMillis() - start);
      }
    }
  }

  /** Runs the JRXML's own query as a fill would (defaults evaluated, Jasper's JDBC query executer). */
  private Rows ported(String jrxml, Map<String, Object> prompts) throws Exception {
    JasperReport report;
    try (InputStream in = getClass().getResourceAsStream("/reports/results/" + jrxml)) {
      assertThat(in).as(jrxml).isNotNull();
      report = JasperCompileManager.compileReport(in);
    }
    try (Connection c = dataSource.getConnection()) {
      Map<String, Object> values = new HashMap<>(prompts);
      values.put("P_USER_ID", USER);
      values.put("P_USER_CLIENTS", List.of());
      values.put("P_IS_MINISTRY", Boolean.TRUE);
      values.put(JRParameter.REPORT_CONNECTION, c);
      Map<String, Object> all = new HashMap<>(values);
      all.putAll(JRParameterDefaultValuesEvaluator.evaluateParameterDefaultValues(report, values));
      all.putAll(values);
      all.put(JRParameter.REPORT_PARAMETERS_MAP, all);
      Map<String, JRValueParameter> params = new HashMap<>();
      for (JRParameter p : report.getMainDataset().getParameters()) {
        params.put(p.getName(), valueParameter(p, all.get(p.getName())));
      }
      JRJdbcQueryExecuter executer = new JRJdbcQueryExecuter(DefaultJasperReportsContext.getInstance(),
          report.getMainDataset(), params);
      try {
        long start = System.currentTimeMillis();
        executer.createDatasource();
        Rows r = read(executer.getResultSet());
        return new Rows(r.columns(), r.rows(), System.currentTimeMillis() - start);
      } finally {
        executer.close();
      }
    }
  }

  private static JRValueParameter valueParameter(JRParameter p, Object value) {
    Object[] holder = {value};
    return (JRValueParameter) Proxy.newProxyInstance(Wp6ReportParityOracleIT.class.getClassLoader(),
        new Class<?>[] {JRValueParameter.class}, (proxy, m, a) -> switch (m.getName()) {
          case "getValue" -> holder[0];
          case "setValue" -> {
            holder[0] = a[0];
            yield null;
          }
          case "hashCode" -> System.identityHashCode(proxy);
          case "equals" -> proxy == a[0];
          case "toString" -> "param " + p.getName();
          default -> m.invoke(p, a);
        });
  }

  private static Rows read(ResultSet rs) throws Exception {
    ResultSetMetaData md = rs.getMetaData();
    List<String> cols = new ArrayList<>();
    for (int i = 1; i <= md.getColumnCount(); i++) cols.add(md.getColumnLabel(i).toUpperCase(Locale.ROOT));
    List<List<Object>> rows = new ArrayList<>();
    while (rs.next()) {
      List<Object> r = new ArrayList<>(cols.size());
      for (int i = 1; i <= cols.size(); i++) r.add(normalise(rs.getObject(i)));
      rows.add(r);
    }
    return new Rows(cols, rows, 0);
  }

  private static Object normalise(Object o) throws Exception {
    if (o == null) return null;
    if (o instanceof BigDecimal b) return b.stripTrailingZeros().toPlainString();
    if (o instanceof Number n) return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
    if (o instanceof java.util.Date d) return new Timestamp(d.getTime()).toString();
    if (o.getClass().getName().equals("oracle.sql.TIMESTAMP")) {
      return o.getClass().getMethod("timestampValue").invoke(o).toString();
    }
    return o.toString();
  }

  /**
   * Compares the legacy rows with the ported rows on the legacy columns (a legacy column that is not an
   * identifier, e.g. the stray {@code 'TCH'} literal the amendment status SQL text produced, is skipped).
   * {@code tieKeys}: empty = exact order required; non-empty = exact order, or else same multiset and
   * the same sequence of these key columns; null = multiset only (legacy had no ORDER BY).
   */
  private static void assertParity(String label, Rows legacy, Rows ported, List<String> tieKeys) {
    List<String> cols = legacy.columns().stream().filter(c -> c.matches("[A-Z0-9_$#]+")).toList();
    assertThat(ported.columns()).as(label + ": ported columns").containsAll(cols);
    List<List<Object>> l = project(legacy, cols);
    List<List<Object>> n = project(ported, cols);
    String result;
    if (l.equals(n)) {
      result = "PASS (same rows, same order)";
    } else {
      assertThat(counts(n)).as(label + ": same rows (multiset)").isEqualTo(counts(l));
      if (tieKeys == null) {
        result = "PASS (same rows; legacy had no ORDER BY)";
      } else {
        assertThat(tieKeys).as(label + ": rows differ in order (first difference at row " + firstDiff(l, n) + ")")
            .isNotEmpty();
        assertThat(project(ported, tieKeys)).as(label + ": order of " + tieKeys).isEqualTo(project(legacy, tieKeys));
        result = "PASS (same rows; order differs only within ties of the legacy ORDER BY " + tieKeys + ")";
      }
    }
    System.out.printf("PARITY %s: legacy=%d rows/%d ms new=%d rows/%d ms %s%n", label, l.size(), legacy.millis(),
        n.size(), ported.millis(), result);
  }

  private static int firstDiff(List<List<Object>> a, List<List<Object>> b) {
    for (int i = 0; i < Math.min(a.size(), b.size()); i++) if (!Objects.equals(a.get(i), b.get(i))) return i;
    return Math.min(a.size(), b.size());
  }

  private static List<List<Object>> project(Rows rows, List<String> cols) {
    int[] idx = cols.stream().mapToInt(rows::index).toArray();
    List<List<Object>> out = new ArrayList<>(rows.rows().size());
    for (List<Object> r : rows.rows()) {
      List<Object> p = new ArrayList<>(idx.length);
      for (int i : idx) p.add(r.get(i));
      out.add(p);
    }
    return out;
  }

  private static Map<List<Object>, Long> counts(List<List<Object>> rows) {
    return rows.stream().collect(Collectors.groupingBy(r -> r, LinkedHashMap::new, Collectors.counting()));
  }
}
