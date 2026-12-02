package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * WP1 parity (docs/reports.md "WP1 notes"): each legacy report procedure, called here as the
 * reference only, against the ported JRXML's plain SQL with the same values on TEST. Skipped unless
 * RESULTS_IT_DB=true. Prints one "WP1 PARITY" line per case.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp1ReportParityOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp1</pre>
 */
class Wp1ReportParityOracleIT extends ReportOracleITSupport {

  static final String USER = "IDIR\\WP1_PARITY";
  static final String BASE = "reports/results/";

  private String mapviewUrl() {
    return new JdbcTemplate(dataSource).queryForObject("SELECT report_parameter_value FROM the.report_group_parameter"
        + " WHERE report_parameter_id = 1 AND report_group_action_code = 'RESULTSRPT'", String.class);
  }

  private static void check(Wp1Parity.Outcome o) {
    System.out.println(o);
    assertThat(o.problems()).as(o.name()).isEmpty();
    assertThat(o.sameSet()).as(o.name()).isTrue();
  }

  // ------------------------------------------------------------ PAS summary

  @Test
  void pasSummary() throws Exception {
    try (Connection c = dataSource.getConnection()) {
      String from = "2000-01-01";
      String to = "2004-12-31";
      var legacy = Wp1Parity.legacy(c, "RSLTRPT_RSLT_PAS_SUMMARY", from, USER, to);
      Map<String, Object> p = new HashMap<>();
      p.put("P_DISTURB_START_FROM", from);
      p.put("P_DISTURB_START_TO", to);
      p.put("P_USER_ID", USER);
      for (String f : List.of("RSLTRPT_RSLT_PAS_SUMMARY.jrxml", "RSLTRPT_RSLT_PAS_SUMMARY_SR1_RESULTSR002_PAS_SUMMARY_SUB.jrxml")) {
        var neu = Wp1Parity.jrxml(c, BASE + "RSLTRPT_RSLT_PAS_SUMMARY/" + f, p);
        assertThat(legacy).isNotEmpty();
        check(Wp1Parity.compare("RSLTRPT_RSLT_PAS_SUMMARY " + f + " " + from + ".." + to, legacy, neu, Set.of()));
      }
    }
  }

  // ------------------------------------------------------------ wildlife tree retention

  /**
   * A WTR case. {@code orgCodes}: the admin district codes {@code org} stands for (used to filter the
   * legacy rows in Java, see {@link #wtr}).
   */
  record Wtr(String name, List<String> org, List<String> orgCodes, List<String> tso, List<String> openCat, String client,
      String locn, String licence, List<String> manUnit, String from, String to, String wtr) {}

  static String all(List<String> values, String sentinel) {
    return values.isEmpty() || (values.size() == 1 && sentinel.equals(values.get(0))) ? "Y" : "N";
  }

  static String legacyList(List<String> values) {
    return values.isEmpty() ? null : String.join(", ", values);
  }

  /** The prompts the report header echoes (they differ when legacy runs without the fixed filters). */
  static final Set<String> WTR_ECHO = Set.of("PARAM_ORG", "PARAM_ORG_UNIT_NAME", "PARAM_DISTURB_END_FROM", "PARAM_DISTURB_END_TO");

  /**
   * Legacy vs new. WP1 round 2 fixes: legacy's "Disturbance End Date" prompts filtered
   * DISTURBANCE_START_DATE and its org filter used OPENING.ORG_UNIT_NO (NULL on ~40% of openings). So
   * when a case sets dates or org units, legacy runs WITHOUT them and its rows are filtered here as
   * intended (DISTURBANCE_END_DATE in range, ORG_UNIT_CODE = the admin district among {@code orgCodes}),
   * which must equal the new rows; the PARAM_* echo columns are then not compared.
   */
  void wtr(Wtr w) throws Exception {
    boolean fixed = !w.org().isEmpty() && !"Y".equals(all(w.org(), "-1")) || w.from() != null || w.to() != null;
    try (Connection c = dataSource.getConnection()) {
      var legacy = Wp1Parity.legacy(c, "RSLTRPT_RSLT_WLDLF_TREE1A_M", fixed ? null : legacyList(w.org()), legacyList(w.tso()),
          legacyList(w.openCat()), w.client(), w.locn(), w.licence(), legacyList(w.manUnit()), USER,
          fixed ? null : w.from(), fixed ? null : w.to(), w.wtr());
      if (fixed) {
        legacy = legacy.stream().filter(r -> {
          String end = r.get("DISTURBANCE_END_DATE");
          if (w.from() != null && (end == null || end.compareTo(w.from()) < 0)) return false;
          if (w.to() != null && (end == null || end.compareTo(w.to()) > 0)) return false;
          return w.orgCodes().isEmpty() || w.orgCodes().contains(r.get("ORG_UNIT_CODE"));
        }).toList();
      }
      Map<String, Object> p = new HashMap<>();
      p.put("pm_org_unit", w.org());
      p.put("pm_tso", w.tso());
      p.put("pm_open_category", w.openCat());
      p.put("pm_management_unit", w.manUnit());
      p.put("p_org_all", all(w.org(), "-1"));
      p.put("p_tso_all", all(w.tso(), "*"));
      p.put("p_open_category_all", all(w.openCat(), "*"));
      p.put("p_man_unit_all", all(w.manUnit(), "*"));
      p.put("pm_open_category_string", String.join(", ", w.openCat()));
      p.put("p_client_number", w.client());
      p.put("p_client_locn", w.locn());
      p.put("P_LICENCE", w.licence());
      p.put("P_DISTURB_END_FROM", w.from());
      p.put("P_DISTURB_END_TO", w.to());
      p.put("P_WTR", w.wtr());
      p.put("P_USER_ID", USER);
      p.put("P_MAPVIEW_URL", mapviewUrl());
      for (String id : List.of("RSLTRPT_RSLT_WLDLF_TREE_RTN1A", "RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV")) {
        var neu = Wp1Parity.jrxml(c, BASE + id + "/" + id + ".jrxml", p);
        if (fixed) {
          int asWas = Wp1Parity.legacy(c, "RSLTRPT_RSLT_WLDLF_TREE1A_M", legacyList(w.org()), legacyList(w.tso()),
              legacyList(w.openCat()), w.client(), w.locn(), w.licence(), legacyList(w.manUnit()), USER, w.from(), w.to(), w.wtr()).size();
          System.out.printf("WP1 PARITY %s %s: legacy as it filtered %d rows, intended %d, new %d%n", id, w.name(), asWas,
              legacy.size(), neu.size());
          assertThat(neu).as("fixed case returns rows").isNotEmpty();
        }
        check(Wp1Parity.compare(id + " " + w.name() + (fixed ? " [vs legacy with the end-date/org fixes applied]" : ""),
            legacy, neu, fixed ? WTR_ECHO : Set.of()));
      }
    }
  }

  @Test
  void wildlifeTreeRetention() throws Exception {
    List<Wtr> cases = new ArrayList<>();
    // no fixed filter: equal to legacy
    cases.add(new Wtr("licence a19233 (lower case)", List.of(), List.of(), List.of("*"), List.of(), null, null, "a19233",
        List.of(), null, null, null));
    cases.add(new Wtr("-All- org, TSO TKA, FTML, TSA 24, WTR<=20", List.of("-1"), List.of(), List.of("TKA"), List.of("FTML"),
        null, null, null, List.of("24-U"), null, null, "20"));
    cases.add(new Wtr("client 00001086/00", List.of(), List.of(), List.of("*"), List.of(), "00001086", "00", null,
        List.of(), null, null, null));
    // fixed: disturbance END date range
    cases.add(new Wtr("licence A19233, end dates 2003-2006", List.of(), List.of(), List.of("*"), List.of(), null, null,
        "A19233", List.of(), "2003-01-01", "2006-12-31", null));
    cases.add(new Wtr("TSO TCH, end dates 2000-2010", List.of(), List.of(), List.of("TCH"), List.of("*"), null, null, null,
        List.of("*"), "2000-01-01", "2010-12-31", null));
    // fixed: org unit on the admin district (TFL54's openings have no OPENING.ORG_UNIT_NO)
    cases.add(new Wtr("licence TFL54, district DSI", List.of("1619"), List.of("DSI"), List.of("*"), List.of(), null, null,
        "TFL54", List.of(), null, null, null));
    for (Wtr w : cases) wtr(w);
  }

  // ------------------------------------------------------------ opening details (main + map subreports)

  /** The JRXML of opening_summary_4: from -Dwp1.os4.dir when set, else the classpath. */
  static String os4(String name) {
    String dir = System.getProperty("wp1.os4.dir");
    return dir == null || dir.isBlank() ? BASE + "opening_summary_4/" + name + ".jrxml" : dir + "/" + name + ".jrxml";
  }

  static final List<String> OPENINGS = List.of("1001570", "1000880", "4662", "11345", "53", "-138200000", "1002800", "-654640000");

  @Test
  void openingDetailsMain() throws Exception {
    try (Connection c = dataSource.getConnection()) {
      for (String id : OPENINGS) {
        var legacy = Wp1Parity.legacy(c, "RSLTRPT_OPENING_SUMMARY_JR", id, USER, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null, null, null, "N", "Y", "N");
        var neu = Wp1Parity.jrxml(c, os4("opening_summary_4"), Map.of("p_opening_id", id, "p_userid", USER));
        check(Wp1Parity.compare("opening_summary_4 main " + id, legacy, neu, Set.of()));
      }
    }
  }

  /**
   * The SELECT of a legacy map procedure (src/test/resources/reports/wp1-parity/&lt;proc&gt;.sql, verbatim but for the S3
   * URL): the procedures themselves fail on TEST (GET_S3_PARAMS: ORA-01403, no APPLICATION_PREFERENCE row).
   */
  private static List<Map<String, String>> reference(Connection c, String proc, String openingId) throws Exception {
    String sql;
    try (var in = Wp1ReportParityOracleIT.class.getResourceAsStream("/reports/wp1-parity/" + proc + ".sql")) {
      sql = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replaceAll("(?m)^--.*$", "").trim();
    }
    try (var ps = c.prepareStatement(sql)) {
      ps.setQueryTimeout(600);
      ps.setString(1, openingId);
      try (var rs = ps.executeQuery()) {
        return Wp1Parity.rows(rs);
      }
    }
  }

  /**
   * The map subreports: legacy's columns except the S3 URL (gone by design). Rows can only differ
   * where the opening has geometry but no rendered image (new rows, by design); these openings have both.
   */
  @Test
  void openingDetailsMapSubreports() throws Exception {
    Map<String, String[]> units = Map.of(
        "Opening_Summary_Site_Plan_MapImg", new String[] {"RSLTRPT_OPENING_SUM_SP_MAP_JR", "OPMAPIMAGEURL"},
        "Opening_Summary_ATU_MapImg", new String[] {"RSLTRPT_OPENING_SUM_ATU_MAP_JR", "ATUMAPIMAGEURL"},
        "Opening_Summary_Forest_Cover_MapImg", new String[] {"RSLTRPT_OPENING_SUM_FC_MAP_JR", "FCMAPIMAGEURL"});
    try (Connection c = dataSource.getConnection()) {
      for (var u : units.entrySet()) {
        for (String id : OPENINGS) {
          List<Map<String, String>> legacy = reference(c, u.getValue()[0], id);
          var neu = Wp1Parity.jrxml(c, os4(u.getKey()), Map.of("p_opening_id", id));
          boolean fc = u.getKey().contains("Forest_Cover");
          Set<String> ignore = new java.util.HashSet<>(Set.of(u.getValue()[1]));
          if (fc) {
            ignore.addAll(FC_HAND_CHECKED);
            handCheckForestCover(c, id, neu);
          }
          check(Wp1Parity.compare(u.getKey() + " " + id, legacy, neu, ignore));
        }
      }
    }
  }

  /** FC map columns from functions the application user can't execute: checked against Java here. */
  static final Set<String> FC_HAND_CHECKED = Set.of("SUBMISSION_TIMESTAMP", "SUBMITTED_BY", "STANDARDS_UNIT_ID",
      "SILV_POLYGON_NO", "SILV_POLYGON_AREA", "REFERENCE_YEAR", "SITE_INDEX", "STOCKING_STATUS_CODE", "STOCKING_TYPE_CODE");

  /**
   * RSLTRPT_GET_FC_DATA_1LINE2 / _FC_SUBMT_TIMESTAMP / _FC_SUBMITTED_BY recomputed in Java from their
   * cursors (current FOREST_COVER for the latest land status day, else that day's archive; each value
   * RPAD to 9 and concatenated in polygon order) and compared with the new SQL's row.
   */
  private void handCheckForestCover(Connection c, String openingId, List<Map<String, String>> rows) throws Exception {
    var jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(c, true));
    java.sql.Timestamp latest = jdbc.queryForObject("SELECT MAX(opening_land_status_date) FROM the.opening_land_status"
        + " WHERE opening_id = ?", java.sql.Timestamp.class, Long.parseLong(openingId));
    List<java.sql.Timestamp> days = jdbc.queryForList("SELECT ols.opening_land_status_date FROM the.opening_land_status ols"
        + " WHERE ols.opening_id = ? AND (EXISTS (SELECT 1 FROM the.forest_cover_map_image f WHERE f.opening_id = ols.opening_id"
        + " AND f.opening_land_status_date = ols.opening_land_status_date) OR (ols.opening_land_status_date = ?"
        + " AND EXISTS (SELECT 1 FROM the.forest_cover f JOIN the.forest_cover_geometry g ON g.forest_cover_id = f.forest_cover_id"
        + " WHERE f.opening_id = ols.opening_id))) ORDER BY 1 DESC", java.sql.Timestamp.class, Long.parseLong(openingId), latest);
    // one new row per image row: compare the distinct days in order
    List<String> expected = new java.util.ArrayList<>();
    for (java.sql.Timestamp day : days) {
      boolean current = latest != null && day.toLocalDateTime().toLocalDate().equals(latest.toLocalDateTime().toLocalDate());
      String src = current
          ? "SELECT ssu.standards_unit_id su, fc.silv_polygon_no pn, fc.silv_polygon_area pa, fc.reference_year ry, fc.site_index si,"
              + " fc.stocking_status_code ss, fc.stocking_type_code st FROM the.forest_cover fc, the.stocking_standard_unit ssu"
              + " WHERE fc.opening_id = ? AND fc.stocking_standard_unit_id = ssu.stocking_standard_unit_id (+)"
              + " ORDER BY fc.silv_polygon_no, fc.stocking_standard_unit_id"
          : "SELECT NVL((SELECT MAX(s.standards_unit_id) FROM the.stocking_standard_unit s WHERE s.stocking_standard_unit_id = a.stocking_standard_unit_id),"
              + " (SELECT MAX(s.standards_unit_id) FROM the.stocking_standard_unit_archive s WHERE s.stocking_standard_unit_id = a.stocking_standard_unit_id)) su,"
              + " a.silv_polygon_no pn, a.silv_polygon_area pa, a.reference_year ry, a.site_index si, a.stocking_status_code ss,"
              + " a.stocking_type_code st FROM the.forest_cover_archive a WHERE a.opening_id = ? AND TRUNC(a.update_timestamp) = TRUNC(?)"
              + " ORDER BY a.silv_polygon_no, a.stocking_standard_unit_id, a.archive_date";
      Object[] args = current ? new Object[] {Long.parseLong(openingId)} : new Object[] {Long.parseLong(openingId), day};
      StringBuilder[] s = new StringBuilder[7];
      for (int i = 0; i < 7; i++) s[i] = new StringBuilder();
      jdbc.query(src, rs -> {
        for (int i = 0; i < 7; i++) {
          String v = rs.getString(i + 1);
          if (v != null) s[i].append(rpad9(v));
        }
      }, args);
      String subTable = current ? "the.forest_cover" : "the.forest_cover_archive";
      String dayCond = current ? "" : " AND TRUNC(f.update_timestamp) = TRUNC(?)";
      String ts = jdbc.queryForObject("SELECT TO_CHAR(MIN(r.submission_timestamp), 'YYYY-MM-DD HH24:MI:SS') FROM the.results_electronic_submission r"
          + " WHERE EXISTS (SELECT 1 FROM " + subTable + " f WHERE f.results_submission_id = r.results_submission_id AND f.opening_id = ?" + dayCond + ")",
          String.class, args);
      String by = jdbc.queryForObject("SELECT MAX(r.submitted_by) FROM the.results_electronic_submission r"
          + " WHERE EXISTS (SELECT 1 FROM " + subTable + " f WHERE f.results_submission_id = r.results_submission_id AND f.opening_id = ?" + dayCond + ")",
          String.class, args);
      StringBuilder e = new StringBuilder();
      for (StringBuilder b : s) e.append(b.isEmpty() ? null : (b.length() > 2000 ? null : b.toString())).append('|');
      e.append(ts).append('|').append(by);
      expected.add(e.toString());
    }
    List<String> actual = new java.util.ArrayList<>();
    String prevDay = null;
    for (Map<String, String> r : rows) {
      StringBuilder a = new StringBuilder();
      for (String col : List.of("STANDARDS_UNIT_ID", "SILV_POLYGON_NO", "SILV_POLYGON_AREA", "REFERENCE_YEAR", "SITE_INDEX",
          "STOCKING_STATUS_CODE", "STOCKING_TYPE_CODE")) {
        a.append(r.get(col)).append('|');
      }
      String t = r.get("SUBMISSION_TIMESTAMP");
      a.append(t == null ? null : t.substring(0, Math.min(19, t.length()))).append('|').append(r.get("SUBMITTED_BY"));
      actual.add(a.toString());
    }
    System.out.println("WP1 PARITY forest cover map hand check " + openingId + ": " + expected.size() + " day(s), "
        + (expected.equals(actual) ? "PASS" : "DIFF expected " + expected + " actual " + actual));
    assertThat(actual).as("FC hand check " + openingId).isEqualTo(expected);
  }

  /** RPAD(v, 9): pad with blanks or cut to 9 characters. */
  static String rpad9(String v) {
    return v.length() >= 9 ? v.substring(0, 9) : v + " ".repeat(9 - v.length());
  }
}
