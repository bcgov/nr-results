package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * WP5 parity (docs/reports.md "WP5 notes"): each ported JRXML query against its legacy procedure on TEST, same
 * prompts, rows compared column by column in order. Calls the legacy procedures (the reference) only here.
 *
 * <pre>DATABASE_HOST=142.34.84.58 RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp5ReportParityOracleIT -Dtest=none \
 *   -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp5</pre>
 *
 * Results are printed and written to {@code <build dir>/reports-it/wp5-parity.txt}.
 */
class Wp5ReportParityOracleIT extends ReportOracleITSupport {

  private static final String DIR = "reports/results/";
  private static final StringBuilder LOG = new StringBuilder();
  private final List<String> failures = new ArrayList<>();

  private static Date date(String iso) {
    return Date.from(LocalDate.parse(iso).atStartOfDay(ZoneId.systemDefault()).toInstant());
  }

  /** Legacy JasperServer passed a multi-select as Collection.toString() without the brackets. */
  private static String jrs(Collection<String> c) {
    return String.join(", ", c);
  }

  private Map<String, Object> engine(Connection c) throws Exception {
    Map<String, Object> p = new HashMap<>();
    p.put("P_USER_ID", "IDIR\\RESULTS_REPORT_IT");
    p.put("P_USER_CLIENTS", List.of());
    p.put("P_IS_MINISTRY", Boolean.TRUE);
    p.put("SUBREPORT_DIR", "");
    p.put("SUBREPORT_EXT", ".jasper");
    p.put("IMAGE_DIR", "");
    try (var st = c.createStatement();
        var rs = st.executeQuery("SELECT report_parameter_value FROM report_group_parameter"
            + " WHERE report_parameter_id = 1 AND report_group_action_code = 'RESULTSRPT'")) {
      p.put("P_MAPVIEW_URL", rs.next() ? rs.getString(1) : "");
    }
    return p;
  }

  private void compare(String label, List<String> fields, List<List<String>> legacy, List<List<String>> modern,
      Set<String> ignore, List<String> orderKeys) {
    List<Integer> keep = new ArrayList<>();
    for (int i = 0; i < fields.size(); i++) if (!ignore.contains(fields.get(i))) keep.add(i);
    List<String> l = project(legacy, keep);
    List<String> m = project(modern, keep);
    String verdict;
    if (l.equals(m)) {
      verdict = "PASS (identical, in order)";
    } else if (orderKeys != null && sorted(l).equals(sorted(m))
        && project(legacy, idx(fields, orderKeys)).equals(project(modern, idx(fields, orderKeys)))) {
      verdict = "PASS (same rows; same ORDER BY key sequence " + orderKeys + "; ties in another order)";
    } else {
      verdict = "FAIL";
      failures.add(label);
      int shown = 0;
      for (int i = 0; i < Math.max(l.size(), m.size()) && shown < 5; i++) {
        String a = i < l.size() ? l.get(i) : "<none>";
        String b = i < m.size() ? m.get(i) : "<none>";
        if (!a.equals(b)) {
          LOG.append("    row ").append(i).append("\n      legacy: ").append(a).append("\n      new   : ").append(b).append('\n');
          shown++;
        }
      }
    }
    String line = String.format("%s: legacy %d rows, new %d rows -> %s%s%n", label, legacy.size(), modern.size(),
        verdict, ignore.isEmpty() ? "" : " (not compared: " + ignore + ")");
    LOG.append(line);
    if (!legacy.isEmpty()) LOG.append("    first legacy row: ").append(legacy.get(0)).append('\n');
    System.out.print(line);
  }

  private static List<Integer> idx(List<String> fields, List<String> names) {
    List<Integer> out = new ArrayList<>();
    for (String n : names) out.add(fields.indexOf(n));
    return out;
  }

  private static List<String> project(List<List<String>> rows, List<Integer> keep) {
    List<String> out = new ArrayList<>();
    for (List<String> r : rows) {
      StringBuilder s = new StringBuilder();
      for (int i : keep) s.append(i < r.size() ? r.get(i) : "<missing>").append(" | ");
      out.add(s.toString());
    }
    return out;
  }

  private static List<String> sorted(List<String> rows) {
    List<String> s = new ArrayList<>(rows);
    s.sort(Comparator.naturalOrder());
    return s;
  }

  @AfterAll
  static void write() throws Exception {
    Path out = Path.of(System.getProperty("results.it.out", "target"), "reports-it");
    Files.createDirectories(out);
    Files.writeString(out.resolve("wp5-parity.txt"), LOG.toString(), StandardOpenOption.CREATE,
        StandardOpenOption.TRUNCATE_EXISTING);
  }

  // ------------------------------------------------------------------ CI04

  @Test
  void ci04() throws Exception {
    String jrxml = DIR + "CI04/CI04.jrxml";
    List<String> fields = Wp5ParityProbe.fields(jrxml);
    try (Connection c = dataSource.getConnection()) {
      Map<String, Object> eng = engine(c);
      // same as legacy (no Geo District selection / -1, no '*' client)
      for (Object[] k : new Object[][] {
          {"CI04 org DKA(21) 2010-04-01..2013-03-31", List.of("21"), List.of(), null, null, "2010-04-01", "2013-03-31"},
          {"CI04 region RTO(1907)+DCK(15), district -1, 2011..2014", List.of("1907", "15"), List.of("-1"), null, null,
              "2011-01-01", "2014-12-31"},
          {"CI04 org DKA(21) licence A%", List.of("21"), List.of(), null, "A%", "2009-01-01", "2013-12-31"},
          {"CI04 org DKA(21) client 00115364", List.of("21"), List.of(), "00115364", null, "2009-01-01", "2013-12-31"}}) {
        @SuppressWarnings("unchecked") List<String> org = (List<String>) k[1];
        @SuppressWarnings("unchecked") List<String> district = (List<String>) k[2];
        compare((String) k[0], fields, ci04Legacy(c, fields, org, district, (String) k[3], (String) k[4], (String) k[5],
            (String) k[6]), ci04Modern(c, eng, jrxml, org, district, (String) k[3], (String) k[4], (String) k[5],
            (String) k[6]), Set.of("DB_NAME"), null);
      }
      // intended fix: '*' client = all (legacy matched nothing); reference = legacy with no client
      compare("CI04 client '*' (fix: = all) vs legacy without client", fields,
          ci04Legacy(c, fields, List.of("21"), List.of(), null, null, "2010-04-01", "2013-03-31"),
          ci04Modern(c, eng, jrxml, List.of("21"), List.of(), "*", null, "2010-04-01", "2013-03-31"),
          Set.of("DB_NAME"), null);
      // intended fix: Geo District filters opening.geo_district_no (legacy: org_unit_no). Org DKA(21) with geo
      // district 17: legacy finds nothing (no opening has org_unit_no 21 and 17), the fix returns the DKA openings
      // in geo district 17, a subset of DKA's (opening and closing NSR never above DKA's totals).
      List<List<String>> legacyGeo = ci04Legacy(c, fields, List.of("21"), List.of("17"), null, null, "2010-04-01",
          "2013-03-31");
      List<List<String>> geo = ci04Modern(c, eng, jrxml, List.of("21"), List.of("17"), null, null, "2010-04-01",
          "2013-03-31");
      List<List<String>> all = ci04Modern(c, eng, jrxml, List.of("21"), List.of(), null, null, "2010-04-01",
          "2013-03-31");
      boolean ok = legacyGeo.isEmpty() && !geo.isEmpty() && geo.size() == all.size();
      for (int i = 0; ok && i < geo.size(); i++) {
        String resp = geo.get(i).get(fields.indexOf("RESPONSIBILITY"));
        if (!resp.equals("OPENING_NSR") && !resp.equals("CLOSING_NSR")) continue;
        for (String f : List.of("MINISTRY", "MAJOR", "MINTEN", "BCTS")) {
          int j = fields.indexOf(f);
          ok &= new java.math.BigDecimal(geo.get(i).get(j)).compareTo(new java.math.BigDecimal(all.get(i).get(j))) <= 0;
        }
      }
      String line = "CI04 Geo District 17 with org DKA(21) (fix: geo_district_no): legacy " + legacyGeo.size()
          + " rows, new " + geo.size() + " rows, within DKA's totals -> " + (ok ? "PASS (intended difference)" : "FAIL") + "\n";
      LOG.append(line);
      System.out.print(line);
      if (!ok) failures.add("CI04 geo district");
    }
    assertThat(failures).as("CI04 parity failures (see reports-it/wp5-parity.txt)").isEmpty();
  }

  private List<List<String>> ci04Legacy(Connection c, List<String> fields, List<String> org, List<String> district,
      String client, String licence, String from, String to) throws Exception {
    return Wp5ParityProbe.legacy(c, "RSLTRPT_NSR_JR_M", fields, jrs(org), jrs(district), "", client, licence, "",
        date(from), date(to));
  }

  private List<List<String>> ci04Modern(Connection c, Map<String, Object> eng, String jrxml, List<String> org,
      List<String> district, String client, String licence, String from, String to) throws Exception {
    Map<String, Object> p = new HashMap<>(eng);
    p.put("pm_org_unit", org);
    p.put("pm_district", district);
    p.put("p_bcts_org_unit_multi", List.of());
    p.put("pm_management_unit", List.of());
    p.put("p_client_number", client);
    p.put("p_license_number", licence);
    p.put("p_land_status_from_date", date(from));
    p.put("p_land_status_to_date", date(to));
    return Wp5ParityProbe.modern(c, jrxml, p);
  }

  // ------------------------------------------------------------------ RSLTRPT_5_YR_PLANNING

  @Test
  void fiveYearPlanning() throws Exception {
    String jrxml = DIR + "RSLTRPT_5_YR_PLANNING/RSLTRPT_5_YR_PLANNING.jrxml";
    List<String> fields = Wp5ParityProbe.fields(jrxml);
    // org, admin zone, client, mgmt unit, open category, base, fund, year
    List<List<String>> cases = new ArrayList<>();
    cases.add(java.util.Arrays.asList("DKA", "*", null, "*", "*", "*", "*", "2020"));
    cases.add(java.util.Arrays.asList("RTO", "*", null, "*", "*", "*", "*", "2019"));
    cases.add(java.util.Arrays.asList("DKA", "*", "00115364", "U-11", "FTLEVY", "*", "GFS", "2020"));
    cases.add(java.util.Arrays.asList("*", "*", null, "U", "*", "PL", "*", "2021"));
    cases.add(java.util.Arrays.asList("DKA", null, "*", "*", "*", "SU", "*", "2018"));
    try (Connection c = dataSource.getConnection()) {
      Map<String, Object> eng = engine(c);
      for (List<String> k : cases) {
        Map<String, Object> p = new HashMap<>(eng);
        p.put("P_ORG", k.get(0));
        p.put("P_ADMIN_ZONE", k.get(1));
        p.put("p_client_number", k.get(2));
        p.put("P_MAN_UNIT", k.get(3));
        p.put("P_OPEN_CATEGORY", k.get(4));
        p.put("P_BASE_CODE", k.get(5));
        p.put("P_SILV_FUND_SRCE_CODE", k.get(6));
        p.put("P_DATE_TYPE_FROM", k.get(7));
        List<List<String>> modern = Wp5ParityProbe.modern(c, jrxml, p);
        List<List<String>> legacy = Wp5ParityProbe.legacy(c, "RSLTRPT_5_YR_PLANNING", fields, k.get(0), k.get(1),
            k.get(2), k.get(3), k.get(4), k.get(5), k.get(6), k.get(7), "PDF", eng.get("P_USER_ID"));
        compare("RSLTRPT_5_YR_PLANNING " + k, fields, legacy, modern, Set.of(), null);
      }
    }
    assertThat(failures).as("5 year planning parity failures").isEmpty();
  }

  // ------------------------------------------------------------------ RSLTRPT_5_YR_COMPLETE

  @Test
  void fiveYearComplete() throws Exception {
    String jrxml = DIR + "RSLTRPT_5_YR_COMPLETE/RSLTRPT_5_YR_COMPLETE.jrxml";
    List<String> fields = Wp5ParityProbe.fields(jrxml);
    record Case(List<String> org, List<String> zone, String client, List<String> mu, List<String> cat,
        List<String> base, List<String> fund, String year) {}
    List<Case> cases = List.of(
        new Case(List.of("21"), List.of(), null, List.of(), List.of(), List.of(), List.of(), "2010"),
        new Case(List.of("1907", "15"), List.of(), "00115364", List.of("11-U"), List.of("FTML"), List.of(),
            List.of("IA", "GFS"), "2010"),
        new Case(List.of("-1"), List.of("*"), null, List.of("*"), List.of("*"), List.of("PL", "SU"), List.of("*"), "2011"),
        new Case(List.of("21"), List.of(), "*", List.of(), List.of(), List.of("PL"), List.of("IA"), "2010"),
        new Case(List.of("21", "-1"), List.of(), null, List.of("11-U", "*"), List.of(), List.of(), List.of(), "2009"));
    try (Connection c = dataSource.getConnection()) {
      Map<String, Object> eng = engine(c);
      for (Case k : cases) {
        Map<String, Object> p = new HashMap<>(eng);
        p.put("pm_org_unit", k.org());
        p.put("P_ADMIN_ZONE_MULTI", k.zone());
        p.put("p_client_number", k.client());
        p.put("pm_management_unit", k.mu());
        p.put("pm_open_category", k.cat());
        p.put("pm_silv_base", k.base());
        p.put("P_SILV_FUND_SRCE_CODE_MULTI", k.fund());
        p.put("P_DATE_TYPE_FROM", k.year());
        List<List<String>> modern = Wp5ParityProbe.modern(c, jrxml, p);
        List<List<String>> legacy = Wp5ParityProbe.legacy(c, "RSLTRPT_5_YR_COMPLETE_M", fields, jrs(k.org()),
            jrs(k.zone()), k.client(), jrs(k.mu()), jrs(k.cat()), jrs(k.base()), jrs(k.fund()), k.year(),
            eng.get("P_USER_ID"));
        compare("RSLTRPT_5_YR_COMPLETE " + k, fields, legacy, modern, Set.of(), null);
      }
      // intended fix: a file with two FOR_CLIENT_LINK 'A' rows (A70026, DSS, 1999-2000 on TEST) no longer counts its
      // activities twice: every new total is at most legacy's, and at least one is lower.
      String dss;
      try (var st = c.createStatement(); var rs = st.executeQuery("SELECT TO_CHAR(org_unit_no) FROM org_unit WHERE org_unit_code = 'DSS'")) {
        rs.next();
        dss = rs.getString(1);
      }
      Map<String, Object> p = new HashMap<>(eng);
      p.put("pm_org_unit", List.of(dss));
      for (String n : List.of("P_ADMIN_ZONE_MULTI", "pm_management_unit", "pm_open_category", "pm_silv_base",
          "P_SILV_FUND_SRCE_CODE_MULTI")) p.put(n, List.of());
      p.put("p_client_number", null);
      p.put("P_DATE_TYPE_FROM", "2000");
      List<List<String>> modern = Wp5ParityProbe.modern(c, jrxml, p);
      List<List<String>> legacy = Wp5ParityProbe.legacy(c, "RSLTRPT_5_YR_COMPLETE_M", fields, dss, "", null, "", "",
          "", "", "2000", eng.get("P_USER_ID"));
      boolean le = modern.size() == legacy.size();
      boolean lower = false;
      for (int i = 0; le && i < modern.size(); i++) {
        for (String f : List.of("HA_TOTAL", "AREA_YR1", "AREA_YR2", "AREA_YR3", "AREA_YR4", "AREA_YR5")) {
          int j = fields.indexOf(f);
          int cmp = new java.math.BigDecimal(modern.get(i).get(j)).compareTo(new java.math.BigDecimal(legacy.get(i).get(j)));
          le &= cmp <= 0;
          lower |= cmp < 0;
        }
      }
      String line = "RSLTRPT_5_YR_COMPLETE DSS 2000 (fix: duplicate 'A' client link): legacy " + legacy.size()
          + " rows, new " + modern.size() + " rows, totals <= legacy and some lower -> "
          + (le && lower ? "PASS (intended difference)" : "FAIL") + "\n";
      LOG.append(line);
      System.out.print(line);
      if (!(le && lower)) failures.add("5 year complete duplicate client link");
    }
    assertThat(failures).as("5 year complete parity failures").isEmpty();
  }

  // ------------------------------------------------------------------ RSLTRPT_REC_SIL_ACC (+ _CSV, subreports)

  /**
   * One run. {@code legacyFrom}/{@code legacyTo}: the completion / submission ranges the reference legacy run gets
   * (null = same as the prompt), and {@code subTo}: drop reference rows submitted after this day (the To-day fix).
   */
  record RecCase(List<String> org, String fia, String compFrom, String compTo, List<String> fund, List<String> base,
      String subFrom, String subTo, String fix, String[] legacyRanges, String subToCut) {
    RecCase(List<String> org, String fia, String compFrom, String compTo, List<String> fund, List<String> base,
        String subFrom, String subTo) {
      this(org, fia, compFrom, compTo, fund, base, subFrom, subTo, null, null, null);
    }
  }

  private static final List<RecCase> REC_CASES = List.of(
      new RecCase(List.of("21"), "SU13DKA001", null, null, List.of(), List.of(), null, null),
      new RecCase(List.of("-1"), "4055L15, 3107001", "2009-01-01", "2013-12-31", List.of(), List.of(), null, null),
      new RecCase(List.of("1907"), null, "2012-04-01", "2013-03-31", List.of("IA"), List.of(), null, null),
      new RecCase(List.of("21"), null, null, null, List.of("*"), List.of("PL"), "2000-01-01", "2026-12-31"),
      new RecCase(List.of("21", "18"), null, "2009-01-01", "2010-12-31", List.of("IA", "FTM"),
          List.of("PL", "SU"), null, null),
      // intended fixes, each against a legacy run that shows the intended rows
      new RecCase(List.of("21"), null, "2013-01-01", null, List.of(), List.of("SU"), null, null,
          "Completion From only = open-ended (legacy: nothing)", new String[] {"2013-01-01", "9999-12-31", null, null}, null),
      new RecCase(List.of("21"), null, null, "2001-12-31", List.of(), List.of("PL"), null, null,
          "Completion To only applies (legacy: ignored)", new String[] {"0001-01-01", "2001-12-31", null, null}, null),
      new RecCase(List.of("21"), null, null, null, List.of(), List.of(), "2014-06-01", "2014-06-29",
          "Submission To includes the whole day (legacy: up to midnight)",
          new String[] {null, null, "2014-06-01", "2014-06-30"}, "2014-06-29"));

  private static Map<String, Object> recParams(Map<String, Object> eng, RecCase k) {
    Map<String, Object> p = new HashMap<>(eng);
    p.put("pm_org_unit", k.org());
    p.put("P_INTER_AGENCY_NO", k.fia());
    p.put("P_COMP_DATE_FROM", k.compFrom());
    p.put("P_COMP_DATE_TO", k.compTo());
    p.put("P_SILV_FUND_SRCE_CODE_MULTI", k.fund());
    p.put("pm_silv_base", k.base());
    p.put("P_ACT_SUB_DATE_FROM", k.subFrom());
    p.put("P_ACT_SUB_DATE_TO", k.subTo());
    return p;
  }

  @Test
  void recipientSilvicultureAccomplishment() throws Exception {
    String jrxml = DIR + "RSLTRPT_REC_SIL_ACC/RSLTRPT_REC_SIL_ACC.jrxml";
    String csv = DIR + "RSLTRPT_REC_SIL_ACC_CSV/RSLTRPT_REC_SIL_ACC_CSV.jrxml";
    String prm = DIR + "RSLTRPT_REC_SIL_ACC/RSLTRPT_REC_SIL_ACC_PRM.jrxml";
    String sub = DIR + "RSLTRPT_REC_SIL_ACC/RSLTRPT_REC_SIL_ACC_SUB.jrxml";
    assertThat(query(csv)).as("the CSV runs the PDF's query").isEqualTo(query(jrxml));
    List<String> fields = Wp5ParityProbe.fields(jrxml);
    List<String> prmFields = Wp5ParityProbe.fields(prm);
    List<String> subFields = Wp5ParityProbe.fields(sub);
    try (Connection c = dataSource.getConnection()) {
      Map<String, Object> eng = engine(c);
      for (RecCase k : REC_CASES) {
        Map<String, Object> p = recParams(eng, k);
        Object[] args = {jrs(k.org()), k.fia(), k.compFrom(), k.compTo(), jrs(k.fund()), jrs(k.base()), k.subFrom(),
            k.subTo(), eng.get("P_USER_ID")};
        if (k.legacyRanges() != null) {
          // the reference legacy run for an intended date fix
          String[] r = k.legacyRanges();
          args = new Object[] {jrs(k.org()), k.fia(), r[0], r[1], jrs(k.fund()), jrs(k.base()), r[2], r[3],
              eng.get("P_USER_ID")};
          List<List<String>> asTyped = Wp5ParityProbe.legacy(c, "RSLTRPT_REC_SIL_ACC_M", fields, jrs(k.org()), k.fia(),
              k.compFrom(), k.compTo(), jrs(k.fund()), jrs(k.base()), k.subFrom(), k.subTo(), eng.get("P_USER_ID"));
          LOG.append("RSLTRPT_REC_SIL_ACC fix '").append(k.fix()).append("': legacy with the prompts as typed returns ")
              .append(asTyped.size()).append(" rows\n");
        }
        List<String> order = List.of("FIA_PROJECT_ID", "ORG_UNIT_NO", "SILV_BASE_CODE", "SILV_FUND_SRCE_CODE");
        List<List<String>> legacy;
        boolean multiFia = k.fia() != null && k.fia().contains(", ");
        if (multiFia) {
          // Legacy fails here (its header procedure returns an extra column -> ORA-00932). Intended fix: the new
          // report lists every number; the reference is the legacy run per number, concatenated in FIA order.
          try {
            Wp5ParityProbe.legacy(c, "RSLTRPT_REC_SIL_ACC_M", fields, args);
            failures.add("legacy RSLTRPT_REC_SIL_ACC_M no longer fails for " + k.fia());
          } catch (java.sql.SQLException expected) {
            LOG.append("RSLTRPT_REC_SIL_ACC legacy with '").append(k.fia()).append("': ")
                .append(expected.getMessage().lines().findFirst().orElse("")).append(" (as expected)\n");
          }
          legacy = new ArrayList<>();
          List<String> numbers = new ArrayList<>(List.of(k.fia().split(", ")));
          numbers.sort(Comparator.naturalOrder());
          for (String one : numbers) {
            Object[] a = args.clone();
            a[1] = one;
            legacy.addAll(Wp5ParityProbe.legacy(c, "RSLTRPT_REC_SIL_ACC_M", fields, a));
          }
        } else {
          legacy = Wp5ParityProbe.legacy(c, "RSLTRPT_REC_SIL_ACC_M", fields, args);
        }
        if (k.subToCut() != null) {
          int j = fields.indexOf("ACT_SUBMITTED_DATE");
          legacy.removeIf(r -> r.get(j).compareTo(k.subToCut()) > 0);
        }
        // intended fix: the procedure swapped these two header columns; the reference swaps them back
        legacy = swap(legacy, fields.indexOf("PARAM_FUND_SRCE_CODE"), fields.indexOf("PARAM_SILV_BASE_CODE"));
        if (k.legacyRanges() != null) {
          // the header columns print the prompts as typed
          for (List<String> r : legacy) {
            r.set(fields.indexOf("PARAM_COMP_DATE_FROM"), String.valueOf(k.compFrom()));
            r.set(fields.indexOf("PARAM_COMP_DATE_TO"), String.valueOf(k.compTo()));
            r.set(fields.indexOf("PARAM_ACT_SUB_DATE_FROM"), String.valueOf(k.subFrom()));
            r.set(fields.indexOf("PARAM_ACT_SUB_DATE_TO"), String.valueOf(k.subTo()));
          }
        }
        compare("RSLTRPT_REC_SIL_ACC(_CSV) " + (k.fix() != null ? "[fix: " + k.fix() + "] " : "") + k
            + (multiFia ? " vs legacy per number" : "") + " (PARAM_FUND_SRCE_CODE/PARAM_SILV_BASE_CODE swap fixed)",
            fields, legacy, Wp5ParityProbe.modern(c, jrxml, p), Set.of(), order);

        // subreport parameters as the main report passes them
        Map<String, Object> sp = new HashMap<>(eng);
        sp.put("P_ORG", jrs(k.org()));
        sp.put("P_INTER_AGENCY_NO", k.fia());
        sp.put("P_COMP_DATE_FROM", k.compFrom());
        sp.put("P_COMP_DATE_TO", k.compTo());
        sp.put("P_SILV_FUND_SRCE_CODE", jrs(k.fund()));
        sp.put("P_SILV_BASE", jrs(k.base()));
        sp.put("P_SILV_BASE_CODE", jrs(k.base()));
        sp.put("P_ACT_SUB_DATE_FROM", k.subFrom());
        sp.put("P_ACT_SUB_DATE_TO", k.subTo());
        sp.put("pm_org_unit", k.org());
        sp.put("pm_silv_base", k.base());
        sp.put("P_SILV_FUND_SRCE_CODE_MULTI", k.fund());
        Object[] typed = {jrs(k.org()), k.fia(), k.compFrom(), k.compTo(), jrs(k.fund()), jrs(k.base()), k.subFrom(),
            k.subTo(), eng.get("P_USER_ID")};
        compare("RSLTRPT_REC_SIL_ACC_PRM " + k, prmFields,
            Wp5ParityProbe.legacy(c, "RSLTRPT_REC_SIL_ACC_PRM_M", prmFields, typed), Wp5ParityProbe.modern(c, prm, sp),
            multiFia ? Set.of("PARAM_INTER_AGENCY_NO") : Set.of(), null);
        // the SUB subreport runs once per FIA group: the first two groups of the legacy rows (incl. a blank one)
        java.util.LinkedHashSet<String> groups = new java.util.LinkedHashSet<>();
        for (List<String> r : legacy) groups.add(r.get(fields.indexOf("FIA_PROJECT_ID")));
        groups.add("null");
        int n = k.subToCut() != null ? 3 : 0;   // the To-day case: SUB totals cannot be cut by timestamp
        for (String g : groups) {
          if (n++ == 3) break;
          String fia = "null".equals(g) ? null : g;
          sp.put("P_INTER_AGENCY_NO", fia);
          Object[] subArgs = args.clone();
          subArgs[1] = fia;
          compare("RSLTRPT_REC_SIL_ACC_SUB fia=" + fia + " " + k, subFields,
              Wp5ParityProbe.legacy(c, "RSLTRPT_REC_SIL_ACC_SUB_M", subFields, subArgs),
              Wp5ParityProbe.modern(c, sub, sp), Set.of(), List.of("SILV_BASE_CODE"));
        }
      }
    }
    assertThat(failures).as("recipient silviculture accomplishment parity failures").isEmpty();
  }

  private static List<List<String>> swap(List<List<String>> rows, int a, int b) {
    List<List<String>> out = new ArrayList<>();
    for (List<String> r : rows) {
      List<String> x = new ArrayList<>(r);
      x.set(a, r.get(b));
      x.set(b, r.get(a));
      out.add(x);
    }
    return out;
  }

  private static String query(String resource) throws Exception {
    try (var in = Wp5ReportParityOracleIT.class.getClassLoader().getResourceAsStream(resource)) {
      return net.sf.jasperreports.engine.xml.JRXmlLoader.load(in).getQuery().getText();
    }
  }
}
