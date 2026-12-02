package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.report.ReportCatalog;
import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import ca.bc.gov.nrs.results.api.report.ReportService;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * WP3 parity on TEST (docs/reports.md "WP3 notes"): RDD005-RDD008 (SQRL_RSLT_RPT_PKG_M) and
 * RSLTRPT_RSLT_FG_OBLIG (RSLTRPT_RSLT_FG_OBLIG_M). Each case runs the ported report through the
 * engine with the given prompts (CSV/PDF, so it also fills end to end), re-executes the SQL the
 * engine bound, and compares its rows with the legacy procedure's cursor called with the arguments
 * the legacy JRXML passed (the reference; calling it is test code only). Prints one
 * "WP3 PARITY" line per case. Skipped unless RESULTS_IT_DB=true.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp3ReportParityOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp3</pre>
 */
class Wp3ReportParityOracleIT extends ReportOracleITSupport {

  // Legacy argument order (the JCRS JRXML {call ...}); "pm_*" are passed as Collection.toString() without brackets.
  static final List<String> SQRL_OPENING = List.of("pm_org_unit", "pm_district", "pm_open_category", "pm_opening_status",
      "pm_management_unit", "pm_file_type", "pm_zone", "pm_subzone", "pm_variant");
  static final List<String> STOCKING = List.of("pm_stocking_status", "pm_stocking_type", "pm_silv_reserve",
      "pm_silv_reserve_objective");
  static final List<String> DIST = List.of("p_disturbance_start_from_date", "p_disturbance_start_to_date");

  static final List<String> RDD005_ARGS = concat(
      List.of("p_license_number", "p_client_number", "p_tsb_ind", "p_interagency_number", "p_lot_number",
          "p_superior_providence_ind"),
      SQRL_OPENING,
      List.of("pm_silv_technique_1", "pm_silv_fund_source", "pm_silv_tree_species_code", "pm_genetic_class"),
      DIST, List.of("p_completed_activity_from_date", "p_completed_activity_to_date"));
  static final List<String> RDD006_ARGS = concat(
      List.of("p_license_number", "p_client_number", "p_tsb_ind", "p_forest_cover_inv_type", "pm_site_index",
          "p_site_index_value", "p_site_index_operator", "p_layer", "p_total_stems_per_ha", "p_total_stems_operator",
          "p_species_1", "p_species_1_percentage", "p_species_1_operator", "p_species_2", "p_species_2_percentage",
          "p_species_2_operator"),
      SQRL_OPENING, STOCKING, DIST);
  static final List<String> RDD007_ARGS = concat(
      List.of("p_license_number", "p_client_number", "p_tsb_ind", "p_forest_cover_inv_type", "pm_site_index",
          "p_site_index_operator", "p_site_index_value", "pm_silv_layer", "p_well_spaced_stems_per_ha",
          "p_well_spaced_stems_operator", "p_species_1", "p_species_1_percentage", "p_species_1_operator", "p_species_2",
          "p_species_2_percentage", "p_species_2_operator"),
      SQRL_OPENING, STOCKING, DIST);
  static final List<String> RDD008_ARGS = concat(
      List.of("p_license_number", "p_client_number", "p_tsb_ind", "pm_site_index", "p_site_index_operator",
          "p_site_index_value"),
      SQRL_OPENING, STOCKING, DIST);
  static final List<String> FG_ARGS = List.of("pm_org_unit", "P_USER_ID", "P_DISTURB_START_DATE", "P_DISTURB_END_DATE");

  /** Legacy JRXML parameter defaults (used when a case leaves the prompt out, as JCRS did). */
  static final Map<String, Object> LEGACY_DEFAULTS = Map.of("p_site_index_operator", "=", "p_total_stems_operator", "=",
      "p_well_spaced_stems_operator", "=", "p_species_1_operator", "=", "p_species_2_operator", "=");

  private final List<Wp3Parity.Captured> captured = new ArrayList<>();
  private ReportService recordingService;

  private ReportService recordingService() {
    if (recordingService == null) {
      Path work = Path.of(System.getProperty("java.io.tmpdir"), "results-reports-it-wp3");
      recordingService = new ReportService(ReportCatalog.load(ReportCatalog.DEFAULT_LOCATION, false),
          Wp3Parity.recording(dataSource, captured), work.toString(), 2, 60, 600, false, "");
    }
    return recordingService;
  }

  @SafeVarargs
  static List<String> concat(List<String>... parts) {
    List<String> out = new ArrayList<>();
    for (List<String> p : parts) out.addAll(p);
    return out;
  }

  static Map<String, Object> p(Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  static String call(String proc, int args) {
    return "{call " + proc + "(?" + ", ?".repeat(args) + ")}";
  }

  /** The arguments the legacy JRXML passed, from the same prompt values. */
  static List<Object> legacyArgs(List<String> order, Map<String, Object> prompts) {
    List<Object> out = new ArrayList<>();
    for (String name : order) {
      Object v = prompts.containsKey(name) ? prompts.get(name) : LEGACY_DEFAULTS.get(name);
      if (name.equals("P_USER_ID")) v = MINISTRY.userId();
      if (v instanceof Collection<?> c) {
        out.add(Wp3Parity.legacyString(c));
      } else if (v != null && name.startsWith("p_") && name.endsWith("_date")) {
        out.add(Timestamp.valueOf(LocalDate.parse((String) v).atStartOfDay())); // JCRS bound java.util.Date
      } else {
        out.add(v);
      }
    }
    return out;
  }

  /** Runs the port through the engine, replays its SQL, calls the legacy procedure, compares. */
  private Wp3Parity.Outcome run(String name, String reportId, String format, String proc, List<String> order,
      Map<String, Object> prompts) throws Exception {
    return run(name, reportId, format, proc, order, prompts, null);
  }

  /**
   * With {@code rewrite}, the reference is the SQL the legacy procedure generated (it prints it with
   * dbms_output before opening the cursor) passed through {@code rewrite}, and the port's bound SQL is
   * passed through the same {@code rewrite} before it is replayed. Used when the procedure fails on
   * TEST (RDD008: its synonym CWA_FOREST_COVER_LAYER_SP is now the view THE.RSLT_FOREST_COVER_SPECIES
   * with FCS_* columns, ORA-00904; the rewrite points it to the base table) or when TEST has no rows
   * for a literal in the query (FG_OBLIG: no FG milestones on FTLEVY/FTFSM openings; the rewrite swaps
   * the category list in both queries so the rest of the logic is compared on real rows).
   */
  private Wp3Parity.Outcome run(String name, String reportId, String format, String proc, List<String> order,
      Map<String, Object> prompts, UnaryOperator<String> rewrite) throws Exception {
    return run(name, reportId, format, proc, order, prompts, prompts, rewrite);
  }

  /**
   * {@code legacyPrompts}: the prompts the legacy procedure gets, when a legacy bug is fixed and the
   * intended result is what legacy gave for an equivalent working selection (e.g. -All- + a district
   * in the port = -All- alone in legacy; a region in the port = no org filter in legacy for a licence
   * inside that region).
   */
  private Wp3Parity.Outcome run(String name, String reportId, String format, String proc, List<String> order,
      Map<String, Object> prompts, Map<String, Object> legacyPrompts, UnaryOperator<String> rewrite) throws Exception {
    captured.clear();
    long t0 = System.currentTimeMillis();
    recordingService().run(reportId, format, prompts, MINISTRY);
    long t1 = System.currentTimeMillis();
    Wp3Parity.Captured main = captured.stream().max(Comparator.comparingInt(c -> c.sql().length())).orElseThrow();
    if (rewrite != null) main = new Wp3Parity.Captured(rewrite.apply(main.sql()), main.binds());
    try (Connection c = dataSource.getConnection()) {
      c.setReadOnly(true);
      Wp3Parity.Table neu = Wp3Parity.replay(c, main);
      long t2 = System.currentTimeMillis();
      Wp3Parity.Table old;
      if (rewrite != null) {
        Map.Entry<String, Wp3Parity.Table> g = Wp3Parity.legacyGeneratedSql(c, call(proc, order.size()), 1,
            legacyArgs(order, legacyPrompts), rewrite);
        System.out.println("WP3 PARITY " + name + ": legacy procedure: " + g.getKey()
            + "; reference = the SQL it generated, rewritten as described in the test");
        old = g.getValue();
      } else {
        old = Wp3Parity.legacy(c, call(proc, order.size()), 1, legacyArgs(order, legacyPrompts));
      }
      long t3 = System.currentTimeMillis();
      Wp3Parity.Outcome o = Wp3Parity.compare(name, old, neu);
      System.out.println(o + " (engine fill " + (t1 - t0) + " ms, new SQL " + (t2 - t1) + " ms, legacy " + (t3 - t2)
          + " ms) prompts=" + prompts + (legacyPrompts == prompts ? "" : " legacy prompts=" + legacyPrompts));
      return o;
    }
  }

  static final UnaryOperator<String> SPECIES_TABLE =
      sql -> sql.replaceAll("(?i)\\bcwa_forest_cover_layer_sp\\b", "THE.FOREST_COVER_LAYER_SPECIES");
  static final UnaryOperator<String> FG_CATEGORIES =
      sql -> sql.replace("IN ('FTLEVY', 'FTFSM')", "IN ('FTML', 'FTWL')");

  private static void same(Wp3Parity.Outcome o) {
    assertThat(o.sameSet() || o.sameWithoutActivitySlots()).as(o.toString()).isTrue();
    assertThat(o.legacyRows()).as(o.name() + ": pick prompts that return rows").isPositive();
  }

  static final String PKG = "SQRL_RSLT_RPT_PKG_M.";

  // ------------------------------------------------------------ RDD005

  @Test
  void rdd005() throws Exception {
    String proc = PKG + "RSLTRPT_RDD005_JR";
    same(run("RDD005 licence TFL55", "RDD005", "CSV", proc, RDD005_ARGS, p("p_license_number", "TFL55")));
    same(run("RDD005 district, species, genetic class, completed range", "RDD005", "CSV", proc, RDD005_ARGS,
        p("pm_org_unit", List.of("1902"), "pm_silv_tree_species_code", List.of("PW", "CW"), "pm_genetic_class",
            List.of("A", "B"), "p_completed_activity_from_date", "1990-01-01", "p_completed_activity_to_date", "2012-12-31")));
    same(run("RDD005 TSA 13-U + TSBs, PL technique, superior provenance N", "RDD005", "CSV", proc, RDD005_ARGS,
        p("pm_management_unit", List.of("13-U"), "p_tsb_ind", "Y", "pm_silv_technique_1", List.of("PL"),
            "p_superior_providence_ind", "N")));
    same(run("RDD005 -1 + client, zone/subzone (lower-case data), disturbance range", "RDD005", "CSV", proc, RDD005_ARGS,
        p("pm_org_unit", List.of("-1"), "p_client_number", "00001109", "pm_zone", List.of("ICH", "MS"),
            "pm_subzone", List.of("mw", "dk"), "p_disturbance_start_from_date", "1980-01-01",
            "p_disturbance_start_to_date", "2010-12-31")));
    // Intended fix: legacy expanded only the first picked TSA (leading blank on the next ones).
    Wp3Parity.Outcome two = run("RDD005 two TSAs + TSBs (deviation: legacy expands only the first)", "RDD005", "CSV",
        proc, RDD005_ARGS, p("pm_management_unit", List.of("13-U", "02-U"), "p_tsb_ind", "Y",
            "p_completed_activity_from_date", "1995-01-01"));
    assertThat(two.newContainsLegacy()).as(two.toString()).isTrue();
    assertThat(two.newRows()).as(two.toString()).isGreaterThan(two.legacyRows());
    // Fix: -All- ('*') picked with another category matched nothing for '*' (legacy: FG only); now all categories.
    Map<String, Object> star = p("p_license_number", "TFL55", "pm_open_category", List.of("*", "FG"));
    Wp3Parity.Outcome starLegacy = run("RDD005 -All- + FG category, legacy as picked (FG only)", "RDD005", "CSV", proc,
        RDD005_ARGS, star);
    assertThat(starLegacy.legacyContainsNew() || starLegacy.sameSet()).as(starLegacy.toString()).isFalse();
    same(run("RDD005 -All- + FG category = all categories (fix)", "RDD005", "CSV", proc, RDD005_ARGS, star,
        p("p_license_number", "TFL55"), null));
  }

  // ------------------------------------------------------------ RDD006

  @Test
  void rdd006() throws Exception {
    String proc = PKG + "RSLTRPT_RDD006_JR";
    same(run("RDD006 licence TFL55", "RDD006", "CSV", proc, RDD006_ARGS,
        p("p_license_number", "TFL55", "pm_layer", List.of("I0"))));
    same(run("RDD006 district, stocking, EVEN, site index O >= 18", "RDD006", "CSV", proc, RDD006_ARGS,
        p("pm_org_unit", List.of("1902"), "pm_stocking_status", List.of("MAT", "NSR"), "p_forest_cover_inv_type", "EVEN",
            "pm_site_index", List.of("O", "E"), "p_site_index_operator", ">=", "p_site_index_value", "18",
            "pm_layer", List.of("I0"))));
    // Fixes: the layer / stems / species prompts and the management unit now filter (legacy ignored them).
    Wp3Parity.Outcome layers = run("RDD006 licence + layer I total stems > 1000 (fix: applies now)", "RDD006", "CSV",
        proc, RDD006_ARGS, p("p_license_number", "TFL55", "pm_layer", List.of("I0"), "p_total_stems_operator", ">",
            "p_total_stems_per_ha", "1000"));
    assertThat(layers.legacyContainsNew()).as(layers.toString()).isTrue();
    assertThat(layers.newRows()).as(layers.toString()).isPositive().isLessThan(layers.legacyRows());
    Wp3Parity.Outcome mu = run("RDD006 district + TSA 13-U + TSBs (fix: management unit applies now)", "RDD006", "CSV",
        proc, RDD006_ARGS, p("pm_org_unit", List.of("1902"), "pm_stocking_status", List.of("MAT", "NSR"),
            "p_forest_cover_inv_type", "EVEN", "pm_site_index", List.of("O", "E"), "p_site_index_operator", ">=",
            "p_site_index_value", "18", "pm_layer", List.of("I0"), "pm_management_unit", List.of("13-U"), "p_tsb_ind", "Y"));
    assertThat(mu.legacyContainsNew()).as(mu.toString()).isTrue();
    assertThat(mu.newRows()).as(mu.toString()).isPositive().isLessThan(mu.legacyRows());
    same(run("RDD006 site index < 15, reserve type", "RDD006", "CSV", proc, RDD006_ARGS,
        p("pm_org_unit", List.of("1832"), "p_site_index_operator", "<", "p_site_index_value", "15",
            "pm_stocking_type", List.of("ART", "NAT"), "pm_layer", List.of("I0"),
            "p_disturbance_start_from_date", "2000-01-01")));
  }

  // ------------------------------------------------------------ RDD007

  @Test
  void rdd007() throws Exception {
    String proc = PKG + "RSLTRPT_RDD007_JR";
    same(run("RDD007 licence TFL55, layer S", "RDD007", "CSV", proc, RDD007_ARGS,
        p("p_license_number", "TFL55", "pm_silv_layer", List.of("S0"))));
    same(run("RDD007 district, layer 1S well spaced >= 400, species 1 PLI", "RDD007", "CSV", proc, RDD007_ARGS,
        p("pm_org_unit", List.of("1902"), "pm_silv_layer", List.of("S1"), "p_well_spaced_stems_operator", ">=",
            "p_well_spaced_stems_per_ha", "400", "p_species_1", "PLI", "p_species_1_operator", ">",
            "p_species_1_percentage", "40")));
    same(run("RDD007 TSA 13-U + TSBs, layers S and 1S (no values), site index > 20", "RDD007", "CSV", proc, RDD007_ARGS,
        p("pm_management_unit", List.of("13-U"), "p_tsb_ind", "Y", "pm_silv_layer", List.of("S0", "S1"),
            "pm_site_index", List.of("O", "E", "I"), "p_site_index_operator", ">", "p_site_index_value", "20")));
    // Fix: -All- with a district now means all (legacy: the district only) = legacy with -All- alone.
    same(run("RDD007 UNEVEN, stocking, -All- with a district = all (fix)", "RDD007", "CSV", proc, RDD007_ARGS,
        p("pm_org_unit", List.of("-1", "1832"), "pm_silv_layer", List.of("S0"), "p_forest_cover_inv_type", "UNEVEN",
            "pm_stocking_status", List.of("IMM")),
        p("pm_org_unit", List.of("-1"), "pm_silv_layer", List.of("S0"), "p_forest_cover_inv_type", "UNEVEN",
            "pm_stocking_status", List.of("IMM")), null));
    // Fix: -All- ('*') management unit matched nothing; now no management-unit filter.
    same(run("RDD007 licence, management unit -All- = all (fix)", "RDD007", "CSV", proc, RDD007_ARGS,
        p("p_license_number", "TFL55", "pm_silv_layer", List.of("S0"), "pm_management_unit", List.of("*")),
        p("p_license_number", "TFL55", "pm_silv_layer", List.of("S0")), null));
    // Intended fix: legacy pasted the layer list into a column name ("rfcsp.S0, S1_well_spaced...") and failed.
    Map<String, Object> multi = p("pm_silv_layer", List.of("S1", "S2"),
        "p_well_spaced_stems_operator", ">=", "p_well_spaced_stems_per_ha", "0");
    captured.clear();
    String csv = new String(recordingService().run("RDD007", "CSV", multi, MINISTRY).content(),
        java.nio.charset.StandardCharsets.UTF_8);
    try (Connection c = dataSource.getConnection()) {
      assertThatThrownBy(() -> Wp3Parity.legacy(c, call(proc, RDD007_ARGS.size()), 1, legacyArgs(RDD007_ARGS, multi)))
          .isInstanceOf(SQLException.class);
    }
    System.out.println("WP3 PARITY RDD007 layers 1S + 2S with well spaced >= 0 (deviation): legacy fails with an "
        + "Oracle error, new returns " + (csv.lines().count() - 1) + " rows");
    assertThat(csv.lines().count()).isGreaterThan(1);
  }

  // ------------------------------------------------------------ RDD008

  @Test
  void rdd008() throws Exception {
    String proc = PKG + "RSLTRPT_RDD008_JR";
    same(run("RDD008 licence TFL55", "RDD008", "CSV", proc, RDD008_ARGS, p("p_license_number", "TFL55"), SPECIES_TABLE));
    same(run("RDD008 licence + site index O/E >= 15", "RDD008", "CSV", proc, RDD008_ARGS,
        p("p_license_number", "TFL55", "pm_site_index", List.of("O", "E"), "p_site_index_operator", ">=",
            "p_site_index_value", "15"), SPECIES_TABLE));
    // Fix: the management unit (with TSB expansion) now filters both branches (legacy: inventory only, no expansion).
    Wp3Parity.Outcome mu = run("RDD008 district DSE 2005 + TSA 13-U, TSB Y (fix: both branches, expanded)", "RDD008",
        "CSV", proc, RDD008_ARGS, p("pm_org_unit", List.of("1902"), "pm_management_unit", List.of("13-U"), "p_tsb_ind", "Y",
            "p_disturbance_start_from_date", "2005-01-01", "p_disturbance_start_to_date", "2005-12-31"), SPECIES_TABLE);
    assertThat(mu.sameSet()).as(mu.toString()).isFalse();
    assertThat(mu.newRows()).as(mu.toString()).isPositive();
    // Fix: a picked region (1910, A19233 is in its district 43) matched no opening; now its districts.
    Map<String, Object> region = p("p_license_number", "A19233", "pm_org_unit", List.of("1910"));
    Wp3Parity.Outcome asPicked = run("RDD008 licence + region 1910, legacy as picked (nothing)", "RDD008", "CSV", proc,
        RDD008_ARGS, region, SPECIES_TABLE);
    assertThat(asPicked.legacyRows()).as(asPicked.toString()).isZero();
    same(run("RDD008 licence + region 1910 = the licence's rows (fix)", "RDD008", "CSV", proc, RDD008_ARGS, region,
        p("p_license_number", "A19233"), SPECIES_TABLE));
    same(run("RDD008 district + stocking + disturbance", "RDD008", "CSV", proc, RDD008_ARGS,
        p("pm_org_unit", List.of("30"), "pm_stocking_status", List.of("MAT"), "p_disturbance_start_from_date", "2005-01-01",
            "p_disturbance_start_to_date", "2006-12-31"), SPECIES_TABLE));
  }

  // ------------------------------------------------------------ RSLTRPT_RSLT_FG_OBLIG

  @Test
  void fgOblig() throws Exception {
    String proc = "RSLTRPT_RSLT_FG_OBLIG_M";
    String r = "RSLTRPT_RSLT_FG_OBLIG";
    // TEST has no FG milestones on FTLEVY/FTFSM openings: the real report is empty in both (checked here)...
    Wp3Parity.Outcome empty = run("FG_OBLIG all org units (TEST: empty in both)", r, "PDF", proc, FG_ARGS, p());
    assertThat(empty.sameSet()).as(empty.toString()).isTrue();
    // ...so the logic is compared with the category list swapped for FTML/FTWL in both queries.
    same(run("FG_OBLIG [FTML/FTWL] all org units, 2000..2010", r, "PDF", proc, FG_ARGS,
        p("P_DISTURB_START_DATE", "2000-01-01", "P_DISTURB_END_DATE", "2010-12-31"), FG_CATEGORIES));
    same(run("FG_OBLIG [FTML/FTWL] region RCB + district DSE", r, "PDF", proc, FG_ARGS,
        p("pm_org_unit", List.of("1903", "1902")), FG_CATEGORIES));
    same(run("FG_OBLIG [FTML/FTWL] -1 alone (all), from 1995", r, "PDF", proc, FG_ARGS,
        p("pm_org_unit", List.of("-1"), "P_DISTURB_START_DATE", "1995-01-01"), FG_CATEGORIES));
    // Fix: -All- with a district now means all (legacy: the district only) = legacy with -All- alone.
    same(run("FG_OBLIG [FTML/FTWL] -All- with a district = all (fix), to 2012", r, "PDF", proc, FG_ARGS,
        p("pm_org_unit", List.of("-1", "1832"), "P_DISTURB_END_DATE", "2012-12-31"),
        p("pm_org_unit", List.of("-1"), "P_DISTURB_END_DATE", "2012-12-31"), FG_CATEGORIES));
  }
}
