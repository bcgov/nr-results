package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.sf.jasperreports.engine.JRQueryChunk;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.fill.JRParameterDefaultValuesEvaluator;
import org.junit.jupiter.api.Test;

/**
 * WP4 parity (docs/reports.md "WP4 notes"): runs each legacy report procedure (the reference; calling
 * it is allowed in this test only) and the plain SQL of the ported JRXML with the same prompts on TEST,
 * and compares the row sets: same columns, same rows (as multisets, since several procedures have no
 * ORDER BY), and, where the procedure has an ORDER BY, the same sequence of its sort keys.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp4ReportParityOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp4</pre>
 *
 * The ported SQL is executed as JasperReports does: parameter defaults evaluated by JasperReports
 * (the derived "-All-" collections), {@code $P{}} bound, {@code $X{IN}} expanded to bound IN lists
 * ("0 = 0" when empty).
 */
class Wp4ReportParityOracleIT extends ReportOracleITSupport {

  private static final String USER = "IDIR\\RESULTS_REPORT_IT";
  /** MONTHS_BETWEEN(SYSDATE, ...) moves between the two runs: compared separately, within 0.001 month. */
  private static final Set<String> SYSDATE_COLUMNS = Set.of("FG_MONTHS_BETWEEN", "FG_MONTHS_LEFT", "MONTHS_BETWEEN", "MONTHS_LEFT");

  // ------------------------------------------------------------------ RDD009-PDF / RDD009-CSV

  @Test
  void rdd009DistrictGroupedByOrgUnit() throws Exception {
    rdd009("RDD009 district DOS, order 3", "1829", null, null, null, null, null, null, "Y", null, "3");
  }

  @Test
  void rdd009RegionWithStatusZoneAndDefaultInd() throws Exception {
    rdd009("RDD009 region ROM, APP, SBS, default N, order 5", "1906", null, null, null, "APP", "SBS", null, "N", "N", "5");
  }

  @Test
  void rdd009FspLatestApprovedPlanName() throws Exception {
    rdd009("RDD009 all orgs, FSP 1924, order 1", null, null, "1924", null, null, null, null, null, null, "1");
  }

  @Test
  void rdd009FspAmendmentClientSubzoneDefaultY() throws Exception {
    rdd009("RDD009 FSP 1924 amendment 7, client 00132192, subzone dw, order 2", null, "00132192", "1924", "7", null, null, "dw", "N", null, "2");
    rdd009("RDD009 district DPG, default Y, order 6", "18", null, null, null, null, null, null, "N", "Y", "6");
  }

  private void rdd009(String name, String org, String client, String fsp, String amendment, String status, String zone,
      String subzone, String comments, String defaultInd, String orderBy) throws Exception {
    Rows legacy = legacy("THE.RSLTRPT_RDD009_JR", org, client, fsp, amendment, status, zone, subzone, comments, defaultInd,
        USER, orderBy);
    Rows pdf = rdd009Ported(org, client, fsp, amendment, status, zone, subzone, comments, defaultInd, orderBy);
    assertParity(name, legacy, pdf, List.of());
    assertThat(sql("RDD009-CSV")).as("RDD009-CSV runs the same query").isEqualTo(sql("RDD009-PDF"));
  }

  /** Intended fixes: Org Unit -1 (-All-) = all org units (legacy: ORA-01403); Default Ind B (Both) = no filter (legacy: nothing). */
  @Test
  void rdd009AllAndBothAreFixed() throws Exception {
    Rows legacyAll = legacy("THE.RSLTRPT_RDD009_JR", null, null, "1924", null, null, null, null, null, null, USER, "1");
    assertIntended("RDD009 Org Unit -1 = legacy with no org unit", legacyAll,
        rdd009Ported("-1", null, "1924", null, null, null, null, null, null, "1"), Set.of());
    assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> legacy("THE.RSLTRPT_RDD009_JR", "-1", null, "1924", null,
        null, null, null, null, null, USER, "1"))).as("legacy RDD009 with -1").isInstanceOf(SQLException.class);
    Rows legacyBoth = legacy("THE.RSLTRPT_RDD009_JR", "1829", null, null, null, null, null, null, null, "B", USER, "3");
    assertThat(legacyBoth.rows()).as("legacy RDD009 with Both").isEmpty();
    assertIntended("RDD009 Default Ind B = legacy with no indicator",
        legacy("THE.RSLTRPT_RDD009_JR", "1829", null, null, null, null, null, null, null, null, USER, "3"),
        rdd009Ported("1829", null, null, null, null, null, null, null, "B", "3"), Set.of());
  }

  private Rows rdd009Ported(String org, String client, String fsp, String amendment, String status, String zone,
      String subzone, String comments, String defaultInd, String orderBy) throws Exception {
    Map<String, Object> p = new HashMap<>();
    p.put("p_org_unit_no", org);
    p.put("p_client_number", client);
    p.put("p_fsp_id", fsp);
    p.put("p_fsp_amendment_number", amendment);
    p.put("p_regime_status", status);
    p.put("p_zone", zone);
    p.put("p_subzone", subzone);
    p.put("p_comments_ind", comments);
    p.put("p_default_district_standards_ind", defaultInd);
    p.put("p_RDD009_order_by_data", orderBy);
    return ported("RDD009-PDF", p);
  }

  // ------------------------------------------------------------------ RDD011

  @Test
  void rdd011AllMilestoneTypesNoFilter() throws Exception {
    rdd011("RDD011 PH+RG+FG, no other filter", new Rdd011().types("PH", "RG", "FG"));
  }

  @Test
  void rdd011ListFilters() throws Exception {
    rdd011("RDD011 RG+FG, DSI, CWH vm 1, declared Y, client 1271 (numeric), licence a49653, APP, FTML, 38-U",
        new Rdd011().types("RG", "FG").org("1619").zone("CWH").subzone("vm").variant("1").declared("Y")
            .client("1271").licence(" a49653 ").status("APP").category("FTML").mgmt("38-U"));
    rdd011("RDD011 PH, geo districts 1619+34, declared N",
        new Rdd011().types("PH").district("1619", "34").declared("N"));
    rdd011("RDD011 RG, management unit NULL-F, status FG", new Rdd011().types("RG").mgmt("NULL-F").status("FG"));
  }

  @Test
  void rdd011DateFilters() throws Exception {
    rdd011("RDD011 RG+FG+PH, due 1990-2030, declared 2000-2025, received 2000-2025, disturbance 1980-2020",
        new Rdd011().types("RG", "FG", "PH").dueFrom("1990-01-01").dueTo("2030-12-31").declaredFrom("2000-01-01")
            .declaredTo("2025-12-31").receivedFrom("2000-01-01").receivedTo("2025-12-31")
            .disturbanceFrom("1980-01-01").disturbanceTo("2020-12-31"));
  }

  /**
   * Intended fixes: an Org Unit region rolls up to its districts (legacy compared org_unit_no only: a region found
   * nothing); a list of only -All- (-1) means no filter (legacy found nothing).
   */
  @Test
  void rdd011RegionAndAllAreFixed() throws Exception {
    assertThat(rdd011Legacy(new Rdd011().types("RG", "FG", "PH").org("1910")).rows()).as("legacy RDD011 region").isEmpty();
    List<String> regionOrgs = strings("SELECT TO_CHAR(org_unit_no) FROM org_unit WHERE rollup_region_no = 1910"
        + " OR rollup_dist_no = 1910 ORDER BY org_unit_no");
    assertIntended("RDD011 region 1910 = legacy with the region's org units",
        rdd011Legacy(new Rdd011().types("RG", "FG", "PH").org(regionOrgs.toArray(String[]::new))),
        rdd011Ported(new Rdd011().types("RG", "FG", "PH").org("1910")), Set.of());
    assertThat(rdd011Legacy(new Rdd011().types("RG", "FG", "PH").org("-1")).rows()).as("legacy RDD011 -All-").isEmpty();
    assertIntended("RDD011 -All- = legacy with no org unit", rdd011Legacy(new Rdd011().types("RG", "FG", "PH")),
        rdd011Ported(new Rdd011().types("RG", "FG", "PH").org("-1")), Set.of());
  }

  private void rdd011(String name, Rdd011 c) throws Exception {
    assertParity(name, rdd011Legacy(c), rdd011Ported(c), List.of());
  }

  private Rows rdd011Legacy(Rdd011 c) throws Exception {
    return legacy("THE.RSLTRPT_RDD011_JR_M", joined(c.org), joined(c.district), c.client, c.licence, joined(c.mgmt),
        joined(c.category), joined(c.status), bracketed(c.zone), bracketed(c.subzone), bracketed(c.variant),
        bracketed(c.types), c.declared, date(c.dueFrom), date(c.dueTo), date(c.declaredFrom), date(c.declaredTo),
        date(c.receivedFrom), date(c.receivedTo), date(c.disturbanceFrom), date(c.disturbanceTo));
  }

  private Rows rdd011Ported(Rdd011 c) throws Exception {
    Map<String, Object> p = new HashMap<>();
    p.put("pm_org_unit", c.org);
    p.put("pm_district", c.district);
    p.put("p_client_number", c.client);
    p.put("p_license_number", c.licence);
    p.put("pm_management_unit", c.mgmt);
    p.put("pm_open_category", c.category);
    p.put("pm_opening_status", c.status);
    p.put("pm_zone", c.zone);
    p.put("pm_subzone", c.subzone);
    p.put("pm_variant", c.variant);
    p.put("pm_silv_milestone_type_code", c.types);
    p.put("p_declared_ind", c.declared);
    p.put("p_milestone_due_from_date", utilDate(c.dueFrom));
    p.put("p_milestone_due_to_date", utilDate(c.dueTo));
    p.put("p_declared_from_date", utilDate(c.declaredFrom));
    p.put("p_declared_to_date", utilDate(c.declaredTo));
    p.put("p_received_from_date", utilDate(c.receivedFrom));
    p.put("p_received_to_date", utilDate(c.receivedTo));
    p.put("p_disturbance_start_from_date", utilDate(c.disturbanceFrom));
    p.put("p_disturbance_start_to_date", utilDate(c.disturbanceTo));
    return ported("RDD011", p);
  }

  // ------------------------------------------------------------------ ISSAWM01_CSV / ISSAWM01_PDF

  private static final List<String> REGEN_ORDER = List.of("CLIENT_NUMBER", "GEO_DISTRICT_NO", "OPENING_ID",
      "STOCKING_STANDARD_UNIT_ID", "SILV_POLYGON_NO");

  @Test
  void regenFreeGrowNoFilter() throws Exception {
    regen("REGEN RG, no filter", new Regen("RG"));
    regen("REGEN FG, no filter", new Regen("FG"));
  }

  @Test
  void regenListFilters() throws Exception {
    Regen r = new Regen("RG");
    r.org = List.of("1910");
    r.zone = List.of("CWH");
    r.subzone = List.of("vm");
    r.variant = List.of("1", "2");
    r.declared = "Y";
    r.client = "00001271";
    r.licence = "a49653";
    r.status = List.of("APP");
    r.category = List.of("FTML");
    r.mgmt = List.of("38-U");
    regen("REGEN RG, region 1910, CWH vm 1/2, declared Y, client, licence, APP, FTML, 38-U", r);
    Regen d = new Regen("FG");
    d.org = List.of("43", "30");
    d.declared = "N";
    d.mgmt = List.of("NULL-F", "24-U");
    regen("REGEN FG, districts DCR+DVA, declared N, mgmt NULL-F/24-U", d);
  }

  @Test
  void regenDateFilters() throws Exception {
    Regen r = new Regen("RG");
    r.dates = new String[] {"1980-01-01", "2020-12-31", "1980-01-01", "2021-12-31", "1990-01-01", "2035-12-31",
        "2000-01-01", "2025-12-31", "2000-01-01", "2025-12-31"};
    regen("REGEN RG, all ten date bounds", r);
  }

  /**
   * Intended fixes: the Geo District prompt filters (by region / district rollup, as the procedure's unreachable
   * v_district_where) and names the districts (legacy ignored it); Opening Category of only -All- (*) = all.
   */
  @Test
  void regenDistrictAndAllCategoryAreFixed() throws Exception {
    Regen all = new Regen("RG");
    Regen byDistrict = new Regen("RG");
    byDistrict.district = List.of("43", "30");
    Regen byOrg = new Regen("RG");
    byOrg.org = List.of("43", "30");
    assertThat(regenLegacy(byDistrict).rows()).as("legacy ignores the Geo District").hasSameSizeAs(regenLegacy(all).rows());
    Rows ported = regenPorted(byDistrict);
    assertThat(ported.rows()).as("REGEN district rows").isNotEmpty();
    assertIntended("REGEN Geo District 43+30 = legacy Org Unit 43+30 (names aside)", regenLegacy(byOrg), ported,
        Set.of("P_ORG_UNIT_NAME", "P_DISTRICT_NAME"));
    String names = strings("SELECT LISTAGG(org_unit_code, ';') WITHIN GROUP (ORDER BY org_unit_no) FROM org_unit"
        + " WHERE org_unit_no IN (43, 30) AND SYSDATE BETWEEN effective_date AND expiry_date").get(0);
    int col = ported.columns().indexOf("P_DISTRICT_NAME");
    assertThat(ported.rows()).allSatisfy(row -> assertThat(row.get(col)).isEqualTo(names));
    Regen star = new Regen("RG");
    star.category = List.of("*");
    assertThat(regenLegacy(star).rows()).as("legacy REGEN category *").isEmpty();
    assertIntended("REGEN Opening Category * = legacy with no category", regenLegacy(all), regenPorted(star), Set.of());
  }

  private void regen(String name, Regen r) throws Exception {
    assertParity(name, regenLegacy(r), regenPorted(r), REGEN_ORDER);
    assertThat(sql("ISSAWM01_PDF")).as("ISSAWM01_PDF runs the same query").isEqualTo(sql("ISSAWM01_CSV"));
  }

  private Rows regenLegacy(Regen r) throws Exception {
    String[] d = r.dates;
    return legacy("THE.RSLTRPT_REGEN_FREEGROW_JR_M", r.type, joined(r.org), joined(r.district), r.client, r.licence,
        joined(r.mgmt), bracketed(r.category), joined(r.status), bracketed(r.zone), bracketed(r.subzone),
        bracketed(r.variant), r.declared, date(d[0]), date(d[1]), date(d[2]), date(d[3]), date(d[4]), date(d[5]),
        date(d[6]), date(d[7]), date(d[8]), date(d[9]));
  }

  private Rows regenPorted(Regen r) throws Exception {
    String[] d = r.dates;
    Map<String, Object> p = new HashMap<>();
    p.put("p_silv_milestone_type_code", r.type);
    p.put("pm_org_unit", r.org);
    p.put("pm_district", r.district);
    p.put("p_client_number", r.client);
    p.put("p_license_number", r.licence);
    p.put("pm_management_unit", r.mgmt);
    p.put("pm_opening_status", r.status);
    p.put("pm_open_category", r.category);
    p.put("pm_zone", r.zone);
    p.put("pm_subzone", r.subzone);
    p.put("pm_variant", r.variant);
    p.put("p_declared_ind", r.declared);
    String[] names = {"p_disturbance_start_from_date", "p_disturbance_start_to_date", "p_disturbance_end_from_date",
        "p_disturbance_end_to_date", "p_milestone_due_from_date", "p_milestone_due_to_date", "p_declared_from_date",
        "p_declared_to_date", "p_received_from_date", "p_received_to_date"};
    for (int i = 0; i < names.length; i++) p.put(names[i], utilDate(d[i]));
    return ported("ISSAWM01_CSV", p);
  }

  // ------------------------------------------------------------------ ISSAWM01

  private static final List<String> ISSAWM01_ORDER = List.of("ORG_UNIT_CODE", "CLIENT_NUMBER", "OPENING_NUMBER",
      "STANDARDS_UNIT_ID");

  @Test
  void issawm01NoFilter() throws Exception {
    issawm01("ISSAWM01 RG, all", new Issawm01("RG"));
    issawm01("ISSAWM01 FG, all, declared N", new Issawm01("FG").declare("N"));
  }

  @Test
  void issawm01OrgAndClientFilters() throws Exception {
    issawm01("ISSAWM01 RG, region 1910", new Issawm01("RG").org("1910"));
    issawm01("ISSAWM01 RG, districts DCR+DVA, FTML", new Issawm01("RG").org("43", "30").category("FTML"));
    issawm01("ISSAWM01 RG, client 00001271 locn 00, forest file A49653",
        new Issawm01("RG").client("00001271").locn("00").file("A49653"));
    issawm01("ISSAWM01 FG, client name prefix 'w'", new Issawm01("FG").name("w"));
  }

  @Test
  void issawm01Periods() throws Exception {
    issawm01("ISSAWM01 RG, due 2000-2030", new Issawm01("RG").due("2000-01-01", "2030-12-31"));
    issawm01("ISSAWM01 RG, received 2005-2025 (replaces due)",
        new Issawm01("RG").due("2000-01-01", "2030-12-31").received("2005-01-01", "2025-12-31"));
  }

  /**
   * Intended fixes: Declared Ind Y keeps declared milestones (legacy returned the undeclared ones, as N); Forest File
   * is upper-cased and trimmed (legacy: lower case found nothing); the map URLs are plain (checked in every case).
   */
  @Test
  void issawm01DeclaredAndForestFileAreFixed() throws Exception {
    Rows legacyY = issawm01Legacy(new Issawm01("RG").declare("Y"));
    Rows legacyN = issawm01Legacy(new Issawm01("RG").declare("N"));
    assertThat(sortedLines(legacyY, legacyY.columns(), false)).as("legacy Declared Y = N")
        .isEqualTo(sortedLines(legacyN, legacyN.columns(), false));
    Rows y = issawm01Ported(new Issawm01("RG").declare("Y"));
    Rows n = issawm01Ported(new Issawm01("RG").declare("N"));
    Rows any = issawm01Ported(new Issawm01("RG"));
    int col = y.columns().indexOf("DECLARE_IND");
    assertThat(y.rows()).as("Declared Y rows").isNotEmpty().allSatisfy(row -> assertThat(row.get(col)).isEqualTo("Y"));
    assertIntended("ISSAWM01 Declared N unchanged", legacyN, n, Set.of());
    assertThat(y.rows().size() + n.rows().size()).as("Y + N = all").isEqualTo(any.rows().size());
    assertThat(issawm01Legacy(new Issawm01("RG").file("a49653")).rows()).as("legacy lower-case forest file").isEmpty();
    assertIntended("ISSAWM01 forest file ' a49653 ' = legacy A49653", issawm01Legacy(new Issawm01("RG").file("A49653")),
        issawm01Ported(new Issawm01("RG").file(" a49653 ")), Set.of());
  }

  private void issawm01(String name, Issawm01 c) throws Exception {
    assertParity(name, issawm01Legacy(c), issawm01Ported(c), ISSAWM01_ORDER);
  }

  private static final Set<String> ISSAWM01_URLS = Set.of("URL_PATH", "SPATIAL_TOOL_HEADER_STR1", "SPATIAL_TOOL_FOOTER_STR1");

  /**
   * The legacy rows with the intended URL fix applied: the procedure turned every & and % into '&' / '%' and padded
   * url_path to 1000 characters; the port returns the plain URL.
   */
  private Rows issawm01Legacy(Issawm01 c) throws Exception {
    Rows raw = issawm01Raw(c);
    List<Integer> urls = new ArrayList<>();
    for (String u : ISSAWM01_URLS) urls.add(raw.columns().indexOf(u));
    List<List<String>> rows = new ArrayList<>();
    for (List<String> row : raw.rows()) {
      List<String> fixed = new ArrayList<>(row);
      for (int i : urls) {
        String v = fixed.get(i);
        if (v != null) {
          assertThat(v).as("legacy ISSAWM01 URL quoting").contains("'");
          fixed.set(i, v.replace("'", "").stripTrailing());
        }
      }
      rows.add(fixed);
    }
    return new Rows(raw.columns(), rows);
  }

  private Rows issawm01Raw(Issawm01 c) throws Exception {
    return legacy("THE.RSLTRPT_REGEN_FG_DUE_YEAR_JR_M", USER, joined(c.org), c.name, c.client, c.locn, c.file,
        joined(c.category), c.dueFrom, c.dueTo, c.declare, c.receivedFrom, c.receivedTo, c.type, null, null, "2", null);
  }

  private Rows issawm01Ported(Issawm01 c) throws Exception {
    Map<String, Object> p = new HashMap<>();
    p.put("p_silv_milestone_type_code", c.type);
    p.put("pm_org_unit", c.org);
    p.put("p_client_name", c.name);
    p.put("p_client_number", c.client);
    p.put("p_client_locn_code", c.locn);
    p.put("p_forest_file_id", c.file);
    p.put("pm_open_category", c.category);
    p.put("p_due_start_year_C", c.dueFrom);
    p.put("p_due_end_year_C", c.dueTo);
    p.put("p_received_start_year_C", c.receivedFrom);
    p.put("p_received_end_year_C", c.receivedTo);
    p.put("p_declare_ind", c.declare);
    Rows rows = ported("ISSAWM01", p);
    int url = rows.columns().indexOf("URL_PATH");
    assertThat(rows.rows()).allSatisfy(row -> assertThat(row.get(url)).doesNotContain("'").doesNotEndWith(" "));
    return rows;
  }

  // ------------------------------------------------------------------ prompt holders

  private static final class Rdd011 {
    List<String> org = List.of(), district = List.of(), mgmt = List.of(), category = List.of(), status = List.of(),
        zone = List.of(), subzone = List.of(), variant = List.of(), types = List.of();
    String client, licence, declared, dueFrom, dueTo, declaredFrom, declaredTo, receivedFrom, receivedTo,
        disturbanceFrom, disturbanceTo;

    Rdd011 types(String... v) { types = List.of(v); return this; }
    Rdd011 org(String... v) { org = List.of(v); return this; }
    Rdd011 district(String... v) { district = List.of(v); return this; }
    Rdd011 zone(String... v) { zone = List.of(v); return this; }
    Rdd011 subzone(String... v) { subzone = List.of(v); return this; }
    Rdd011 variant(String... v) { variant = List.of(v); return this; }
    Rdd011 status(String... v) { status = List.of(v); return this; }
    Rdd011 category(String... v) { category = List.of(v); return this; }
    Rdd011 mgmt(String... v) { mgmt = List.of(v); return this; }
    Rdd011 declared(String v) { declared = v; return this; }
    Rdd011 client(String v) { client = v; return this; }
    Rdd011 licence(String v) { licence = v; return this; }
    Rdd011 dueFrom(String v) { dueFrom = v; return this; }
    Rdd011 dueTo(String v) { dueTo = v; return this; }
    Rdd011 declaredFrom(String v) { declaredFrom = v; return this; }
    Rdd011 declaredTo(String v) { declaredTo = v; return this; }
    Rdd011 receivedFrom(String v) { receivedFrom = v; return this; }
    Rdd011 receivedTo(String v) { receivedTo = v; return this; }
    Rdd011 disturbanceFrom(String v) { disturbanceFrom = v; return this; }
    Rdd011 disturbanceTo(String v) { disturbanceTo = v; return this; }
  }

  private static final class Regen {
    final String type;
    List<String> org = List.of(), district = List.of(), mgmt = List.of(), category = List.of(), status = List.of(),
        zone = List.of(), subzone = List.of(), variant = List.of();
    String client, licence, declared;
    String[] dates = new String[10];

    Regen(String type) { this.type = type; }
  }

  private static final class Issawm01 {
    final String type;
    List<String> org = List.of(), category = List.of();
    String name, client, locn, file, declare, dueFrom, dueTo, receivedFrom, receivedTo;

    Issawm01(String type) { this.type = type; }
    Issawm01 org(String... v) { org = List.of(v); return this; }
    Issawm01 category(String... v) { category = List.of(v); return this; }
    Issawm01 name(String v) { name = v; return this; }
    Issawm01 client(String v) { client = v; return this; }
    Issawm01 locn(String v) { locn = v; return this; }
    Issawm01 file(String v) { file = v; return this; }
    Issawm01 declare(String v) { declare = v; return this; }
    Issawm01 due(String from, String to) { dueFrom = from; dueTo = to; return this; }
    Issawm01 received(String from, String to) { receivedFrom = from; receivedTo = to; return this; }
  }

  // ------------------------------------------------------------------ harness

  record Rows(List<String> columns, List<List<String>> rows) {}

  /** What JCRS passed for a multi-select via pm_x_string: Collection.toString() without the brackets. */
  private static String joined(List<String> v) {
    String s = v.toString();
    return s.substring(1, s.length() - 1);
  }

  /** What JCRS pasted for '$P!{pm_x}': Collection.toString(). */
  private static String bracketed(List<String> v) {
    return v.toString();
  }

  private static Timestamp date(String iso) {
    return iso == null ? null : Timestamp.valueOf(LocalDate.parse(iso).atStartOfDay());
  }

  /** As the engine converts a DATE prompt for a java.util.Date parameter. */
  private static java.util.Date utilDate(String iso) {
    return iso == null ? null : java.util.Date.from(LocalDate.parse(iso).atStartOfDay(ZoneId.systemDefault()).toInstant());
  }

  /** Calls the legacy procedure: OUT ref cursor first, then the given IN arguments. */
  private Rows legacy(String proc, Object... args) throws SQLException {
    StringBuilder call = new StringBuilder("{call ").append(proc).append("(?");
    for (int i = 0; i < args.length; i++) call.append(", ?");
    call.append(")}");
    try (Connection c = dataSource.getConnection(); CallableStatement cs = c.prepareCall(call.toString())) {
      cs.registerOutParameter(1, Types.REF_CURSOR);
      for (int i = 0; i < args.length; i++) bind(cs, i + 2, args[i]);
      cs.execute();
      try (ResultSet rs = cs.getObject(1, ResultSet.class)) {
        return read(rs);
      }
    }
  }

  private final Map<String, JasperReport> compiled = new HashMap<>();

  private JasperReport report(String id) throws Exception {
    JasperReport r = compiled.get(id);
    if (r == null) {
      try (InputStream in = getClass().getClassLoader().getResourceAsStream("reports/results/" + id + "/" + id + ".jrxml")) {
        assertThat(in).as(id + " JRXML on the classpath").isNotNull();
        r = JasperCompileManager.compileReport(in);
      }
      compiled.put(id, r);
    }
    return r;
  }

  private String sql(String id) throws Exception {
    StringBuilder b = new StringBuilder();
    for (JRQueryChunk ch : report(id).getQuery().getChunks()) {
      b.append(ch.getType()).append(':').append(ch.getText()).append('|');
    }
    return b.toString();
  }

  /** Runs the ported JRXML's query as JasperReports would, with the engine identity parameters. */
  private Rows ported(String id, Map<String, Object> prompts) throws Exception {
    JasperReport report = report(id);
    Map<String, Object> in = new HashMap<>(prompts);
    in.put("P_USER_ID", USER);
    in.put("P_USER_CLIENTS", List.of());
    in.put("P_IS_MINISTRY", Boolean.TRUE);
    in.put("P_MAPVIEW_URL", mapviewUrl());
    Map<String, Object> values = JRParameterDefaultValuesEvaluator.evaluateParameterDefaultValues(report, in);
    values.putAll(in);
    StringBuilder sql = new StringBuilder();
    List<Object> binds = new ArrayList<>();
    for (JRQueryChunk ch : report.getQuery().getChunks()) {
      switch (ch.getType()) {
        case JRQueryChunk.TYPE_TEXT -> sql.append(ch.getText());
        case JRQueryChunk.TYPE_PARAMETER -> {
          assertThat(values).as(id + " parameter " + ch.getText()).containsKey(ch.getText());
          sql.append('?');
          binds.add(values.get(ch.getText()));
        }
        case JRQueryChunk.TYPE_CLAUSE_TOKENS -> {
          String[] t = ch.getTokens();
          assertThat(t[0].trim()).as(id + " clause").isEqualToIgnoringCase("IN");
          Collection<?> list = (Collection<?>) values.get(t[2].trim());
          if (list == null || list.isEmpty()) {
            sql.append("0 = 0");
          } else {
            sql.append(t[1].trim()).append(" IN (").append(String.join(", ", java.util.Collections.nCopies(list.size(), "?")))
                .append(')');
            binds.addAll(list);
          }
        }
        default -> throw new AssertionError(id + ": unexpected query chunk " + ch.getType() + " " + ch.getText());
      }
    }
    try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
      for (int i = 0; i < binds.size(); i++) bind(ps, i + 1, binds.get(i));
      try (ResultSet rs = ps.executeQuery()) {
        return read(rs);
      }
    }
  }

  private String mapview;

  private String mapviewUrl() throws SQLException {
    if (mapview == null) {
      try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(
          "SELECT report_parameter_value FROM the.report_group_parameter"
              + " WHERE report_parameter_id = 1 AND report_group_action_code = 'RESULTSRPT'");
          ResultSet rs = ps.executeQuery()) {
        mapview = rs.next() && rs.getString(1) != null ? rs.getString(1) : "";
      }
    }
    return mapview;
  }

  /** Binds as JRJdbcQueryExecuter does (java.util.Date as a timestamp). */
  private static void bind(PreparedStatement ps, int i, Object v) throws SQLException {
    if (v == null) ps.setNull(i, Types.VARCHAR);
    else if (v instanceof Timestamp t) ps.setTimestamp(i, t);
    else if (v instanceof java.util.Date d) ps.setTimestamp(i, new Timestamp(d.getTime()));
    else if (v instanceof String s) ps.setString(i, s);
    else ps.setObject(i, v);
  }

  private static Rows read(ResultSet rs) throws SQLException {
    ResultSetMetaData md = rs.getMetaData();
    List<String> cols = new ArrayList<>();
    for (int i = 1; i <= md.getColumnCount(); i++) cols.add(md.getColumnLabel(i).toUpperCase(Locale.ROOT));
    List<List<String>> rows = new ArrayList<>();
    while (rs.next()) {
      List<String> row = new ArrayList<>();
      for (int i = 1; i <= cols.size(); i++) {
        row.add(rs.getString(i));
      }
      rows.add(row);
    }
    return new Rows(cols, rows);
  }

  /** An intended difference: the port's rows equal the given (adjusted) legacy run, ignoring some columns. */
  private static void assertIntended(String name, Rows expected, Rows ported, Set<String> ignore) {
    List<String> cols = new ArrayList<>(expected.columns());
    cols.removeAll(ignore);
    List<String> a = sortedLines(expected, cols, false);
    List<String> b = sortedLines(ported, cols, false);
    System.out.printf("INTENDED %-98s expected %6d rows, new %6d rows: %s%n", name, expected.rows().size(),
        ported.rows().size(), a.equals(b) ? "PASS" : "DIFF");
    assertThat(b).as(name).isEqualTo(a);
  }

  /** First-column values of a read-only query. */
  private List<String> strings(String query) throws SQLException {
    List<String> out = new ArrayList<>();
    try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(query);
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) out.add(rs.getString(1));
    }
    return out;
  }

  /** Same column names; same rows (multiset, in legacy column order); same sequence of the legacy ORDER BY keys. */
  private static void assertParity(String name, Rows legacy, Rows ported, List<String> orderKeys) {
    assertThat(ported.columns()).as(name + ": columns").containsExactlyInAnyOrderElementsOf(legacy.columns());
    List<String> a = sortedLines(legacy, legacy.columns(), false);
    List<String> b = sortedLines(ported, legacy.columns(), false);
    String result = a.equals(b) ? "PASS" : "DIFF";
    System.out.printf("PARITY %-100s legacy %6d rows, new %6d rows: %s%n", name, legacy.rows().size(), ported.rows().size(),
        result);
    if (!a.equals(b)) {
      List<String> onlyLegacy = new ArrayList<>(a);
      onlyLegacy.removeAll(b);
      List<String> onlyNew = new ArrayList<>(b);
      onlyNew.removeAll(a);
      System.out.println("  only legacy (first 5): " + onlyLegacy.stream().limit(5).toList());
      System.out.println("  only new    (first 5): " + onlyNew.stream().limit(5).toList());
    }
    assertThat(b).as(name + ": rows").isEqualTo(a);
    for (String col : legacy.columns()) {
      if (!SYSDATE_COLUMNS.contains(col)) continue;
      List<BigDecimal> x = numbers(legacy, col);
      List<BigDecimal> y = numbers(ported, col);
      assertThat(y).as(name + ": " + col + " count").hasSameSizeAs(x);
      for (int i = 0; i < x.size(); i++) {
        if (x.get(i) == null || y.get(i) == null) {
          assertThat(y.get(i)).as(name + ": " + col).isEqualTo(x.get(i));
        } else {
          assertThat(y.get(i).subtract(x.get(i)).abs()).as(name + ": " + col).isLessThan(new BigDecimal("0.001"));
        }
      }
    }
    if (!orderKeys.isEmpty()) {
      assertThat(sortedLines(ported, orderKeys, true)).as(name + ": ORDER BY " + orderKeys)
          .isEqualTo(sortedLines(legacy, orderKeys, true));
    }
  }

  /** One column's values as numbers, sorted (nulls first). */
  private static List<BigDecimal> numbers(Rows r, String col) {
    int i = r.columns().indexOf(col);
    List<BigDecimal> out = new ArrayList<>();
    for (List<String> row : r.rows()) out.add(row.get(i) == null ? null : new BigDecimal(row.get(i)));
    out.sort(java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()));
    return out;
  }

  /** Each row as one line of the given columns (SYSDATE columns masked); sorted unless {@code keepOrder}. */
  private static List<String> sortedLines(Rows r, List<String> columns, boolean keepOrder) {
    Map<String, Integer> index = new LinkedHashMap<>();
    for (int i = 0; i < r.columns().size(); i++) index.put(r.columns().get(i), i);
    List<String> lines = new ArrayList<>();
    for (List<String> row : r.rows()) {
      StringBuilder s = new StringBuilder();
      for (String col : columns) {
        s.append(col).append('=').append(SYSDATE_COLUMNS.contains(col) ? "~" : row.get(index.get(col))).append(" | ");
      }
      lines.add(s.toString());
    }
    if (!keepOrder) lines.sort(null);
    return lines;
  }
}
