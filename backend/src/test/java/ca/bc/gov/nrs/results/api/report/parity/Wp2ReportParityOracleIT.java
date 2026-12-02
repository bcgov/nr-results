package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import net.sf.jasperreports.engine.JRField;
import net.sf.jasperreports.engine.JasperReport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * WP2 parity (docs/reports.md "WP2 notes"): RDD001-RDD004 (SQRL_RSLT_RPT_PKG_M) and the % PAS opening
 * report (RSLTRPT_RSLT_PAS_OPENING_M, PDF and CSV units) on TEST. Each case calls the legacy procedure
 * the way the legacy JRXML did (the reference; test code only) and fills the ported JRXML with the same
 * prompt values, then compares the field values of every row. Skipped unless RESULTS_IT_DB=true. Prints
 * one "WP2 PARITY" line per case.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp2ReportParityOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp2</pre>
 */
class Wp2ReportParityOracleIT extends ReportOracleITSupport {

  static final String USER = "IDIR\\WP2_PARITY";

  // The legacy JRXMLs' query strings (JCRS Reports/<unit>_files/<unit>_jrxml.data).
  static final String RDD001_CALL = "{call SQRL_RSLT_RPT_PKG_M.RSLTRPT_RDD001_JR($P{oracle_ref_cursor}, $P{p_license_number},"
      + " $P{p_client_number}, $P{p_tsb_ind}, $P{pm_org_unit_string}, $P{pm_district_string}, $P{pm_open_category_string},"
      + " $P{pm_opening_status_string}, $P{pm_management_unit_string}, $P{pm_file_type_string}, $P{pm_zone_string},"
      + " $P{pm_subzone_string}, $P{pm_variant_string}, $P{p_opening_when_updated_from_date}, $P{p_opening_when_updated_to_date},"
      + " $P{p_disturbance_start_from_date}, $P{p_disturbance_start_to_date}, $P{p_disturbance_end_from_date},"
      + " $P{p_disturbance_end_to_date})}";
  static final String RDD002_CALL = "{call SQRL_RSLT_RPT_PKG_M.RSLTRPT_RDD002_JR($P{oracle_ref_cursor},$P{p_license_number},"
      + "$P{p_client_number},$P{p_tsb_ind},$P{p_standards_unit_type},$P{p_milestone_type},$P{p_declared_ind},$P{p_dep_ind},"
      + "$P{pm_org_unit_string},$P{pm_district_string},$P{pm_open_category_string},$P{pm_opening_status_string},"
      + "$P{pm_management_unit_string},$P{pm_file_type_string},$P{pm_zone_string},$P{pm_subzone_string},$P{pm_variant_string},"
      + "$P{p_milestone_due_from_date},$P{p_milestone_due_to_date},$P{p_declared_from_date},$P{p_declared_to_date},"
      + "$P{p_received_from_date},$P{p_received_to_date},$P{p_disturbance_start_from_date},$P{p_disturbance_start_to_date} )}";
  static final String RDD003_CALL = "{call SQRL_RSLT_RPT_PKG_M.RSLTRPT_RDD003_JR( $P{oracle_ref_cursor}, $P{p_license_number},"
      + " $P{p_client_number}, $P{p_tsb_ind}, $P{pm_org_unit_string}, $P{pm_district_string}, $P{pm_open_category_string},"
      + " $P{pm_opening_status_string}, $P{pm_management_unit_string}, $P{pm_file_type_string}, $P{pm_zone_string},"
      + " $P{pm_subzone_string}, $P{pm_variant_string}, $P{pm_silvicultural_system_string}, $P{pm_disturbance_string},"
      + " $P{p_disturbance_start_from_date}, $P{p_disturbance_start_to_date}, $P{p_disturbance_end_from_date},"
      + " $P{p_disturbance_end_to_date} )}";
  static final String RDD004_CALL = "{call SQRL_RSLT_RPT_PKG_M.RSLTRPT_RDD004_JR( $P{oracle_ref_cursor}, $P{p_license_number},"
      + " $P{p_client_number}, $P{p_interagency_number}, $P{p_activity_type}, $P{p_tsb_ind}, $P{pm_org_unit_string},"
      + " $P{pm_district_string}, $P{pm_open_category_string}, $P{pm_opening_status_string}, $P{pm_management_unit_string},"
      + " $P{pm_file_type_string}, $P{pm_zone_string}, $P{pm_subzone_string}, $P{pm_variant_string}, $P{pm_silv_base_string},"
      + " $P{pm_silv_technique_string}, $P{pm_silv_method_string}, $P{pm_silv_fund_source_string},"
      + " $P{p_disturbance_start_from_date}, $P{p_disturbance_start_to_date}, $P{p_planned_activity_from_date},"
      + " $P{p_planned_activity_to_date}, $P{p_completed_activity_from_date}, $P{p_completed_activity_to_date} )}";
  static final String PAS_CALL = "{call RSLTRPT_RSLT_PAS_OPENING_M( REPORT_CURSOR => $P{ORACLE_REF_CURSOR},"
      + " P_ORG => $P{pm_org_unit_string}, P_TSO => $P{pm_tso_string}, P_OPEN_CATEGORY => $P{PM_EVAL_OPEN_CATEGORY},"
      + " P_CLIENT_NUMBER => $P{p_client_number}, P_CLIENT_LOCN => $P{p_client_locn}, P_USER_ID => $P{P_USER_ID},"
      + " P_LICENCE => $P{P_LICENCE}, P_MAN_UNIT => $P{pm_management_unit_string}, P_TIMBER_MARK => $P{P_TIMBER_MARK},"
      + " P_CUTTING_PERMIT => $P{P_CUTTING_PERMIT}, P_BEC_ZONE => $P{P_BEC_ZONE}, P_BEC_SUBZONE => $P{P_BEC_SUBZONE},"
      + " P_DISTURB_START_FROM => $P{P_DISTURB_START_FROM}, P_DISTURB_START_TO => $P{P_DISTURB_START_TO},"
      + " P_UPDATE_FROM => $P{P_UPDATE_FROM}, P_UPDATE_TO => $P{P_UPDATE_TO}, P_PAS => $P{P_PAS}, P_FORMAT => $P{P_FORMAT} )}";

  static final List<String> SQRL_LISTS = List.of("pm_org_unit", "pm_district", "pm_open_category", "pm_opening_status",
      "pm_management_unit", "pm_file_type", "pm_zone", "pm_subzone", "pm_variant", "pm_silvicultural_system",
      "pm_disturbance", "pm_silv_base", "pm_silv_technique", "pm_silv_method", "pm_silv_fund_source", "pm_tso");

  static Date d(String iso) {
    return Date.from(LocalDate.parse(iso).atStartOfDay(ZoneId.systemDefault()).toInstant());
  }

  /** key, value pairs */
  static Map<String, Object> p(Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  private String mapviewUrl() {
    return new JdbcTemplate(dataSource).queryForObject("SELECT the.crs_get_mapview_url('1', 'RESULTSRPT') FROM dual", String.class);
  }

  /**
   * An intended difference (docs/reports.md "WP2 notes", round 2 fixes): the legacy side runs with
   * {@code legacyPrompts} merged over the prompts (an input the legacy procedure handled the intended way), keeps
   * the rows {@code legacyKeep} accepts, and is reduced to distinct rows; both sides blank the {@code blank} fields;
   * the new side keeps the rows {@code newKeep} accepts.
   */
  static final class Fix {
    final Map<String, Object> legacyPrompts = new LinkedHashMap<>();
    BiPredicate<List<JRField>, List<Object>> legacyKeep = (f, r) -> true;
    BiPredicate<List<JRField>, List<Object>> newKeep = (f, r) -> true;
    final java.util.Set<String> blank = new java.util.HashSet<>();
    boolean distinctLegacy;
    String what = "";

    Fix legacy(Object... kv) { legacyPrompts.putAll(p(kv)); return this; }
    Fix legacyKeep(BiPredicate<List<JRField>, List<Object>> k) { legacyKeep = k; return this; }
    Fix newKeep(BiPredicate<List<JRField>, List<Object>> k) { newKeep = k; return this; }
    Fix blank(String... names) { blank.addAll(List.of(names)); return this; }
    Fix distinct() { distinctLegacy = true; return this; }
    Fix what(String w) { what = w; return this; }
  }

  static Fix fix(String what) {
    return new Fix().what(what);
  }

  /** The value of field {@code name} (case-insensitive) in a row. */
  static Object val(List<JRField> fields, List<Object> row, String name) {
    for (int i = 0; i < fields.size(); i++) {
      if (fields.get(i).getName().equalsIgnoreCase(name)) return row.get(i);
    }
    throw new IllegalArgumentException("no field " + name);
  }

  private static List<List<Object>> blank(List<JRField> fields, List<List<Object>> rows, java.util.Set<String> names) {
    if (names.isEmpty()) return rows;
    List<List<Object>> out = new java.util.ArrayList<>();
    for (List<Object> r : rows) {
      List<Object> x = new java.util.ArrayList<>(r);
      for (int i = 0; i < fields.size(); i++) {
        if (names.stream().anyMatch(fields.get(i).getName()::equalsIgnoreCase)) x.set(i, null);
      }
      out.add(x);
    }
    return out;
  }

  /** Runs one case: legacy call vs the ported JRXML filled with the same prompts. */
  private Wp2Parity.Outcome run(String name, String jrxml, String call, String cursor, Map<String, Object> prompts) throws Exception {
    return run(name, jrxml, call, cursor, prompts, null);
  }

  private Wp2Parity.Outcome run(String name, String jrxml, String call, String cursor, Map<String, Object> prompts, Fix fix)
      throws Exception {
    JasperReport report = Wp2Parity.capturing("reports/results/" + jrxml);
    List<JRField> fields = Wp2Parity.fields(report);
    Map<String, Object> filled = new HashMap<>();
    Map<String, Object> legacy = new HashMap<>();
    for (String l : SQRL_LISTS) {
      filled.put(l, List.of());
    }
    filled.putAll(prompts);
    Map<String, Object> legacyIn = new HashMap<>(filled);
    if (fix != null) legacyIn.putAll(fix.legacyPrompts);
    for (Map.Entry<String, Object> e : legacyIn.entrySet()) {
      legacy.put(e.getKey(), e.getValue());
      if (e.getValue() instanceof Collection<?> c) legacy.put(e.getKey() + "_string", Wp2Parity.legacyString(c));
    }
    // the legacy PAS JRXML's PM_EVAL_OPEN_CATEGORY
    Collection<?> cats = (Collection<?>) legacyIn.get("pm_open_category");
    legacy.put("PM_EVAL_OPEN_CATEGORY", cats == null ? "*"
        : Arrays.toString(cats.toArray()).replace("[", "").replace("]", "").replace(", ", ","));
    String mapview = mapviewUrl();
    filled.put("P_USER_ID", USER);
    filled.put("P_MAPVIEW_URL", mapview);
    filled.put("P_USER_CLIENTS", List.of());
    filled.put("P_IS_MINISTRY", Boolean.TRUE);
    legacy.put("P_USER_ID", USER);
    for (String s : List.of("p_license_number", "p_client_number", "p_tsb_ind", "p_standards_unit_type", "p_milestone_type",
        "p_declared_ind", "p_dep_ind", "p_interagency_number", "p_activity_type", "p_client_locn", "P_LICENCE", "P_TIMBER_MARK",
        "P_CUTTING_PERMIT", "P_BEC_ZONE", "P_BEC_SUBZONE", "P_DISTURB_START_FROM", "P_DISTURB_START_TO", "P_UPDATE_FROM",
        "P_UPDATE_TO", "P_PAS", "P_FORMAT", "p_opening_when_updated_from_date", "p_opening_when_updated_to_date",
        "p_disturbance_start_from_date", "p_disturbance_start_to_date", "p_disturbance_end_from_date",
        "p_disturbance_end_to_date", "p_milestone_due_from_date", "p_milestone_due_to_date", "p_declared_from_date",
        "p_declared_to_date", "p_received_from_date", "p_received_to_date", "p_planned_activity_from_date",
        "p_planned_activity_to_date", "p_completed_activity_from_date", "p_completed_activity_to_date")) {
      legacy.putIfAbsent(s, null);
    }
    try (Connection c = dataSource.getConnection()) {
      c.setReadOnly(true);
      long t0 = System.currentTimeMillis();
      List<List<Object>> old = Wp2Parity.legacy(c, call, cursor, legacy, fields);
      long t1 = System.currentTimeMillis();
      List<List<Object>> neu = Wp2Parity.ported(c, report, filled);
      long t2 = System.currentTimeMillis();
      int oldRows = old.size();
      int newRows = neu.size();
      if (fix != null) {
        old = blank(fields, old.stream().filter(r -> fix.legacyKeep.test(fields, r)).toList(), fix.blank);
        if (fix.distinctLegacy) {
          java.util.Map<String, List<Object>> d = new java.util.LinkedHashMap<>();
          for (List<Object> r : old) d.putIfAbsent(Wp2Parity.keys(List.of(r)).get(0), r);
          old = List.copyOf(d.values());
        }
        neu = blank(fields, neu.stream().filter(r -> fix.newKeep.test(fields, r)).toList(), fix.blank);
      }
      Wp2Parity.Outcome o = Wp2Parity.compare(name, fields, old, neu);
      System.out.println(o + (fix == null ? "" : " [intended difference: " + fix.what + "; raw legacy=" + oldRows
          + " new=" + newRows + (fix.legacyPrompts.isEmpty() ? "" : ", legacy run with " + fix.legacyPrompts) + "]")
          + " (legacy " + (t1 - t0) + " ms, new " + (t2 - t1) + " ms) params=" + prompts);
      return o;
    }
  }

  private static void same(Wp2Parity.Outcome o) {
    assertThat(o.sameSet() || o.sameSetStable()).as(o.toString()).isTrue();
  }

  // ------------------------------------------------------------ RDD001

  /** The districts of the region of {@code district} (what a picked region now selects), and the region. */
  private List<String> regionOf(String district) {
    return new JdbcTemplate(dataSource).queryForList("SELECT TO_CHAR(org_unit_no) FROM the.org_unit WHERE rollup_region_no ="
        + " (SELECT rollup_region_no FROM the.org_unit WHERE org_unit_no = ?) ORDER BY 1", String.class, Integer.valueOf(district));
  }

  private String region(String district) {
    return new JdbcTemplate(dataSource).queryForObject("SELECT TO_CHAR(rollup_region_no) FROM the.org_unit WHERE org_unit_no = ?",
        String.class, Integer.valueOf(district));
  }

  static BiPredicate<List<JRField>, List<Object>> notNull(String field) {
    return (f, r) -> val(f, r, field) != null;
  }

  static BiPredicate<List<JRField>, List<Object>> before(String field, Date limit) {
    return (f, r) -> val(f, r, field) == null || ((Date) val(f, r, field)).before(limit);
  }

  @Test
  void rdd001() throws Exception {
    String j = "RDD001/RDD001.jrxml";
    same(run("RDD001 two districts", j, RDD001_CALL, "oracle_ref_cursor", p("pm_org_unit", List.of("1827", "1610"))));
    same(run("RDD001 TSA 01-U + TSBs", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("01-U"), "p_tsb_ind", "Y")));
    same(run("RDD001 TSA 02-U no TSB, category/status/file type, disturbance start", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("02-U", "02D-V"), "p_tsb_ind", "N", "pm_open_category", List.of("FTML", "P87"),
            "pm_opening_status", List.of("APP"), "pm_file_type", List.of("A01"),
            "p_disturbance_start_from_date", d("2000-01-01"), "p_disturbance_start_to_date", d("2012-12-31"))));
    same(run("RDD001 BEC zone/subzone/variant + geo district + updated", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_district", List.of("1827", "56"), "pm_zone", List.of("IDF", "SBS"), "pm_subzone", List.of("dk", "dw"),
            "pm_variant", List.of("3", "1"), "p_opening_when_updated_from_date", d("2005-01-01"))));
    // fixes
    same(run("RDD001 end date to only", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("-1"), "p_license_number", "A02035", "p_client_number", "00002468",
            "p_disturbance_end_to_date", d("2015-01-01")),
        fix("an opening without a disturbance end date no longer passes a date range")
            .legacyKeep(notNull("disturbance_end_date"))));
    same(run("RDD001 -All- (-1) with a district", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("-1", "1827"), "p_license_number", "A02035"),
        fix("-1 anywhere = all org units").legacy("pm_org_unit", List.of())));
    same(run("RDD001 -All- (*) with a category", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_open_category", List.of("*", "FTML"), "pm_management_unit", List.of("38-U")),
        fix("* = all categories").legacy("pm_open_category", List.of())));
    String region = region("1619");
    same(run("RDD001 a region", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of(region), "pm_management_unit", List.of("38-U")),
        fix("a region selects its districts").legacy("pm_org_unit", regionOf("1619"))));
    same(run("RDD001 two TSAs + TSBs", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("01-U", "02-U"), "p_tsb_ind", "Y"),
        fix("every picked TSA brings its TSBs (the proc expanded only the first)")
            .legacy("pm_management_unit", List.of("01-U", "02-U", "01B-V", "01D-V", "01E-V", "01F-V", "01G-V", "01I-V", "01K-V",
                "01L-V", "01M-V", "02C-V", "02D-V", "02E-V", "02F-V", "02G-V"), "p_tsb_ind", "N")
            .blank("mgmt_unit_id", "mgmt_unit_type_code", "mgmt_unit_description")));
    same(run("RDD001 updated to (whole day)", j, RDD001_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1619"), "p_opening_when_updated_to_date", d("2010-06-30")),
        fix("the To day counts whole").legacy("p_opening_when_updated_to_date", d("2010-07-01"))
            .legacyKeep(before("opening_when_updated", d("2010-07-01")))));
  }

  // ------------------------------------------------------------ RDD002

  /** RDD002 dedup: legacy gave one row per milestone of the unit; only extent_feasible_declared_ind differed. */
  static Fix perUnit(String what) {
    return fix(what + "; one row per standards unit (legacy: one per milestone)").distinct().blank("extent_feasible_declared_ind");
  }

  @Test
  void rdd002() throws Exception {
    // TEST has few STOCKING_MILESTONE rows (1233); most are on DSI (1619) / TSA 38.
    String j = "RDD002/RDD002.jrxml";
    same(run("RDD002 RG declared Y, DSI", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1619"), "p_milestone_type", "RG", "p_declared_ind", "Y"), perUnit("")));
    same(run("RDD002 FG due range, EVEN, three districts", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1619", "30", "43"), "p_milestone_type", "FG", "p_standards_unit_type", "EVEN",
            "p_milestone_due_from_date", d("2010-01-01"), "p_milestone_due_to_date", d("2030-12-31")), perUnit("")));
    same(run("RDD002 PH declared both, received from", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1619"), "p_milestone_type", "PH", "p_declared_ind", "B",
            "p_received_from_date", d("2005-01-01")), perUnit("")));
    same(run("RDD002 PH ignores due dates", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("43", "18"), "p_milestone_type", "PH", "p_milestone_due_from_date", d("2030-01-01")),
        perUnit("")));
    same(run("RDD002 dep Both", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1619"), "p_milestone_type", "RG", "p_dep_ind", "B"),
        perUnit("Both = no filter (legacy filtered on 'B': nothing)").legacy("p_dep_ind", null)));
    same(run("RDD002 RG declared range, TSA 38-U + TSB, disturbance start", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("38-U"), "p_tsb_ind", "Y", "p_milestone_type", "RG",
            "p_declared_from_date", d("2008-01-01"), "p_declared_to_date", d("2018-12-31"),
            "p_disturbance_start_from_date", d("1990-01-01")), perUnit("")));
    // dep N: the indicator of the chosen milestone (legacy: of any milestone of the unit)
    Wp2Parity.Outcome o = run("RDD002 dep N (PH)", j, RDD002_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1619"), "p_milestone_type", "PH", "p_dep_ind", "N"),
        perUnit("the chosen milestone's extent-practicable indicator").legacy("p_dep_ind", null));
    assertThat(o.newRows()).isPositive().isLessThanOrEqualTo(o.legacyRows());
  }

  // ------------------------------------------------------------ RDD003

  @Test
  void rdd003() throws Exception {
    String j = "RDD003/RDD003.jrxml";
    same(run("RDD003 TSA 02-U", j, RDD003_CALL, "oracle_ref_cursor", p("pm_management_unit", List.of("02-U"))));
    same(run("RDD003 silv system + disturbance + dates", j, RDD003_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("02-U", "05-U"), "pm_silvicultural_system", List.of("CLEAR", "SELEC"),
            "pm_disturbance", List.of("L"), "p_disturbance_start_from_date", d("2005-01-01"),
            "p_disturbance_end_to_date", d("2020-12-31"))));
    same(run("RDD003 -All- (*) management unit with a district", j, RDD003_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("*", "02-U"), "pm_org_unit", List.of("1619")),
        fix("* = all management units").legacy("pm_management_unit", List.of())));
  }

  // ------------------------------------------------------------ RDD004

  @Test
  void rdd004() throws Exception {
    String j = "RDD004/RDD004.jrxml";
    same(run("RDD004 Completed PL technique IA fund, TSA 02-U", j, RDD004_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("02-U"), "p_activity_type", "Completed", "pm_silv_base", List.of("PL"),
            "pm_silv_technique", List.of("PL"), "pm_silv_fund_source", List.of("IA", "VG"))));
    same(run("RDD004 Planned SBF fund, dates", j, RDD004_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("02-U"), "p_activity_type", "Planned", "pm_silv_fund_source", List.of("SBF"),
            "p_planned_activity_from_date", d("2000-01-01"))));
    same(run("RDD004 Both, no code lists, district + completed range", j, RDD004_CALL, "oracle_ref_cursor",
        p("pm_org_unit", List.of("1827", "1610"), "p_activity_type", "Both",
            "p_completed_activity_from_date", d("2000-01-01"), "p_completed_activity_to_date", d("2025-12-31"))));
    same(run("RDD004 -All- (*) silv base", j, RDD004_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("02-U"), "p_activity_type", "Completed", "pm_silv_base", List.of("*", "PL"),
            "pm_silv_fund_source", List.of("IA")),
        fix("* = all bases").legacy("pm_silv_base", List.of())));
  }

  /** RDD004 with Activity Type Both and a technique: the proc joins the same table function alias twice (it runs). */
  @Test
  void rdd004BothWithTechnique() throws Exception {
    same(run("RDD004 Both + technique", "RDD004/RDD004.jrxml", RDD004_CALL, "oracle_ref_cursor",
        p("pm_management_unit", List.of("02-U"), "p_activity_type", "Both", "pm_silv_technique", List.of("PL"))));
  }

  // ------------------------------------------------------------ % PAS opening (PDF and CSV units)

  /** Without a disturbance date range the port keeps openings that have no disturbance start date. */
  static Fix withoutDisturbance() {
    return fix("openings without a disturbance start date appear when no disturbance range is given")
        .newKeep(notNull("DISTURBANCE_START_DATE"));
  }

  @Test
  void pasOpening() throws Exception {
    String pdf = "RSLTRPT_RSLT_PAS_OPENING/RSLTRPT_RSLT_PAS_OPENING.jrxml";
    String csv = "RSLTRPT_RSLT_PAS_OPENING_CSV/RSLTRPT_RSLT_PAS_OPENING_CSV.jrxml";
    String csvCall = PAS_CALL.replace("$P{P_FORMAT}", "'CSV'");
    Map<String, Object> all = p("pm_org_unit", List.of("-1"), "pm_tso", List.of("*"), "P_PAS", "5",
        "P_DISTURB_START_FROM", "2015-01-01", "P_DISTURB_START_TO", "2015-12-31", "P_FORMAT", "PDF");
    same(run("PAS all, 2015, PAS>=5", pdf, PAS_CALL, "ORACLE_REF_CURSOR", all));
    Map<String, Object> csvAll = new LinkedHashMap<>(all);
    csvAll.remove("P_FORMAT");
    same(run("PAS CSV all, 2015, PAS>=5", csv, csvCall, "ORACLE_REF_CURSOR", csvAll));
    Map<String, Object> orgs = new LinkedHashMap<>(all);
    orgs.put("pm_org_unit", List.of("-1", "1827"));
    same(run("PAS -All- (-1) with a district", pdf, PAS_CALL, "ORACLE_REF_CURSOR", orgs,
        fix("-1 anywhere = all org units").legacy("pm_org_unit", List.of("-1"))
            .blank("PARAM_ORG", "PARAM_ORG_UNIT_NAME")));
    same(run("PAS region/district, mgmt units (with -All-), update window", pdf, PAS_CALL, "ORACLE_REF_CURSOR",
        p("pm_org_unit", List.of("1827", "1610", "46", "1619"), "pm_tso", List.of("*"), "P_PAS", "0", "P_FORMAT", "PDF",
            "pm_management_unit", List.of("02-U", "05-U", "38-U", "*"),
            "P_UPDATE_FROM", "2005-01-01", "P_UPDATE_TO", "2025-12-31"),
        withoutDisturbance().what("* = all management units; no disturbance range = openings without the date too")
            .legacy("pm_management_unit", List.of("*")).blank("PARAM_MAN_UNIT", "PARAM_MAN_UNIT_DESC")));
    same(run("PAS client + licence + BEC (lower case)", pdf, PAS_CALL, "ORACLE_REF_CURSOR",
        p("pm_tso", List.of("*"), "P_PAS", "0", "P_FORMAT", "PDF", "p_client_number", "00132188", "p_client_locn", "00",
            "P_LICENCE", "a18700", "P_BEC_ZONE", "idf"), withoutDisturbance()));
    same(run("PAS client only", pdf, PAS_CALL, "ORACLE_REF_CURSOR",
        p("pm_tso", List.of("*"), "P_PAS", "0", "P_FORMAT", "PDF", "p_client_number", "00001271"), withoutDisturbance()));
    same(run("PAS TSO list, open category -All-", pdf, PAS_CALL, "ORACLE_REF_CURSOR",
        p("pm_tso", List.of("TCH", "TSG", "TST", "TKA"), "pm_open_category", List.of("*", "FTML"), "P_PAS", "1",
            "P_FORMAT", "PDF"), withoutDisturbance()));
  }

  /**
   * Picking opening categories (other than -All-) breaks the legacy procedure: it builds
   * v_open_category as comma + quoted list + comma (the commas outside the quotes), so the dynamic SQL reads
   * "AND (((,'FTML,P87', &lt;&gt; '13NULL13') ..." and fails with ORA-00936 (proc line 489). The port filters on
   * the picked categories, as the procedure intended.
   */
  @Test
  void pasOpeningCategoryLegacyFails() throws Exception {
    String jrxml = "RSLTRPT_RSLT_PAS_OPENING/RSLTRPT_RSLT_PAS_OPENING.jrxml";
    Map<String, Object> prompts = p("pm_tso", List.of("*"), "P_PAS", "0", "P_FORMAT", "PDF",
        "pm_open_category", List.of("FTML", "P87"), "P_DISTURB_START_FROM", "2010-01-01", "P_DISTURB_START_TO", "2015-12-31");
    String msg = "";
    try {
      run("PAS category FTML,P87", jrxml, PAS_CALL, "ORACLE_REF_CURSOR", prompts);
    } catch (java.sql.SQLException ex) {
      msg = ex.getMessage();
    }
    System.out.println("WP2 PARITY PAS category FTML,P87: legacy fails: " + msg.lines().findFirst().orElse(""));
    assertThat(msg).contains("ORA-00936");
    JasperReport report = Wp2Parity.capturing("reports/results/" + jrxml);
    Map<String, Object> filled = new HashMap<>(prompts);
    filled.putAll(p("pm_org_unit", List.of(), "pm_management_unit", List.of(), "P_USER_ID", USER, "P_MAPVIEW_URL", ""));
    try (Connection c = dataSource.getConnection()) {
      List<List<Object>> rows = Wp2Parity.ported(c, report, filled);
      int cat = Wp2Parity.fields(report).stream().map(JRField::getName).toList().indexOf("OPEN_CATEGORY_CODE_DESC");
      System.out.println("WP2 PARITY PAS category FTML,P87: new=" + rows.size());
      assertThat(rows).isNotEmpty().allSatisfy(r -> assertThat(r.get(cat)).isIn("FTML", "P87"));
    }
  }
}
