package ca.bc.gov.nrs.results.api.parity.sql;

import ca.bc.gov.nrs.results.api.parity.sql.DynamicSqlDriver.Issued;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Representative inputs for the dynamic builders whose branches need related values the generic
 * driver cannot guess (a role that matches a user type, a project key with fixed positions, a
 * date type together with dates). Each sample builds the criteria the way the service would and
 * calls the builder or DAO; the SQL is recorded by the driver. A sample that no longer fits the
 * code (renamed component, changed signature) is reported as a problem rather than failing.
 */
final class SqlSamples {

  private static final String API = "ca.bc.gov.nrs.results.api.";
  private static final String INBOX = API + "inbox.Inbox201Dao";
  private static final String PROJ_QUERY = API + "projects.Proj520Query";
  private static final String PROJ_REQUEST = API + "projects.Proj520Request";
  private static final String OPENING_SEARCH = API + "search.opening.OpeningSearchDao";
  private static final String STD_UNIT_SEARCH = API + "search.stdunit.StandardsUnitSearchDao";
  private static final String STANDARDS_QUERY = API + "search.standards.StandardsSearchQuery";
  private static final String STANDARDS_SERVICE = API + "search.standards.StandardsSearchService";
  private static final String TOMBSTONE = API + "opening.tombstone.TombstoneDao";
  private static final String TOMBSTONE_RESOLVED = API + "opening.tombstone.TombstoneCriteria$Resolved";
  private static final String BEC = API + "search.bgc.BecFields";

  private static final LocalDate FROM = LocalDate.of(2024, 4, 1);
  private static final LocalDate TO = LocalDate.of(2025, 3, 31);

  private SqlSamples() {}

  /** Runs every sample; problems are appended to {@code problems}. */
  static List<Issued> run(DynamicSqlDriver d, List<String> problems) {
    List<Issued> out = new ArrayList<>();
    for (Map.Entry<String, Supplier<List<Issued>>> s : samples(d).entrySet()) {
      try {
        out.addAll(s.getValue().get());
      } catch (RuntimeException | LinkageError e) {
        problems.add("sample " + s.getKey() + ": " + e);
      }
    }
    return out;
  }

  private static Map<String, Supplier<List<Issued>>> samples(DynamicSqlDriver d) {
    Map<String, Supplier<List<Issued>>> m = new java.util.LinkedHashMap<>();
    // docs/legacy/plsql-catalog.md RESULTS_520_PROJECT_SEARCH: a full project id, then a partial
    // id with every other criterion, for each date type.
    m.put("Proj520 full project id", () -> d.sample(PROJ_QUERY, "build",
        proj(d, "SU2024DCK001", "", "")));
    for (String dateType : List.of("START", "COMPLETE", "UPDATE")) {
      m.put("Proj520 criteria " + dateType, () -> d.sample(PROJ_QUERY, "build",
          proj(d, "SU2024", dateType, "2024-04-01")));
    }
    // RESULTS_201 inbox: each user type / role branch, with and without preapproved.
    for (String[] who : new String[][] {
        {"L", null}, {"M", "RESULTS_VIEW_ONLY"}, {"M", "RESULTS_SYSTEM_ADMIN"}, {"M", null}}) {
      for (boolean pre : new boolean[] {false, true}) {
        for (String sort : new String[] {"T", "S"}) {
          m.put("Inbox201 " + who[0] + "/" + who[1] + " pre=" + pre + " sort=" + sort,
              () -> d.sample(INBOX, "search", inbox(d, who[0], who[1], pre, sort, false)));
        }
      }
      m.put("Inbox201 " + who[0] + "/" + who[1] + " all criteria",
          () -> d.sample(INBOX, "search", inbox(d, who[0], who[1], true, "T", true)));
    }
    // Opening search (RESULTS_OPENING_SEARCH): every date type, client and tenure criteria.
    for (String dateType : List.of("Disturbance", "Regen Delay", "Free Growing", "Update", "")) {
      for (boolean viewable : new boolean[] {false, true}) {
        m.put("OpeningSearch " + dateType + " viewable=" + viewable, () -> {
          Object c = d.record(OPENING_SEARCH + "$Criteria", openingCriteria(dateType, viewable));
          List<Issued> out = new ArrayList<>(d.sample(OPENING_SEARCH, "count", c));
          out.addAll(d.sample(OPENING_SEARCH, "page", c, 0, 20));
          return out;
        });
      }
    }
    // Standards unit search: each date type ("D", "RD", "FG", "U"), BEC fields, sort orders.
    for (String dateType : List.of("D", "RD", "FG", "U", "")) {
      for (String sort : List.of("L", "O")) {
        m.put("StdUnitSearch " + dateType + " sort=" + sort, () -> {
          Map<String, Object> v = openingCriteria(dateType, true);
          v.remove("blockStatus");
          v.remove("openingStatusCode");
          // A standards id switches most criteria off; use it on the no-date runs only.
          v.put("standardsId", dateType.isEmpty() ? 1L : null);
          v.put("sortBy", sort);
          v.put("bec", d.record(BEC, Map.of("bgcZoneCode", "IDF", "bgcSubzoneCode", "dk",
              "bgcVariant", "1", "bgcPhase", "a", "becSiteSeriesCd", "01", "becSiteSeriesPhaseCd", "a",
              "becSeral", "x")));
          Object c = d.record(STD_UNIT_SEARCH + "$Criteria", v);
          List<Issued> out = new ArrayList<>(d.sample(STD_UNIT_SEARCH, "count", c));
          out.addAll(d.sample(STD_UNIT_SEARCH, "page", c, 0, 20));
          return out;
        });
      }
    }
    // Standards search (RESULTS_501): every criterion, then the paged wrapper of the service.
    m.put("StandardsSearch all criteria", () -> {
      Object c = d.record(STANDARDS_QUERY + "$Criteria", standardsCriteria());
      Object q = d.callStatic(STANDARDS_QUERY, "build", c);
      List<Issued> out = new ArrayList<>(d.sample(STANDARDS_QUERY, "build", c));
      out.addAll(d.sample(STANDARDS_SERVICE, "page", q, 0));
      return out;
    });
    // Tombstone GET: every opening-number piece and the district, with and without client search.
    for (boolean clientSearch : new boolean[] {false, true}) {
      m.put("Tombstone criteria clientSearch=" + clientSearch, () -> {
        Map<String, Object> v = new HashMap<>();
        v.put("openingNumber1", "92J");
        v.put("openingNumber2", "001");
        v.put("openingNumber3", "1.1");
        v.put("openingNumber4", "12");
        v.put("licenseeOpeningId", "L1");
        v.put("clientNumber", "00012345");
        v.put("clientLocnCode", "00");
        v.put("timberMark", "TM1");
        v.put("forestFileId", "A12345");
        v.put("cuttingPermitId", "01");
        v.put("adminDistrictNo", 1L);
        v.put("clientSearch", clientSearch);
        return d.sample(TOMBSTONE, "build", d.record(TOMBSTONE_RESOLVED, v));
      });
    }
    // Code lists that need a filter (CodeListService.list cases).
    for (String[] list : new String[][] {
        {"results.lookup.silvCommTypCodesFiltered", "OPENING"}, {"results.lookup.adminZoneCodes", "1"},
        {"results.lookup.orgUnitFiltered", "1"}, {"results.lookup.frpaDisturbanceList", "1"},
        {"results.lookup.getForCvrObsDate", "1"}, {"sil.lookup.fileStatusFiltered", "T"},
        {"sil.lookup.filteredFileTypeCodes", "T"}, {"sil.lookup.orgUnitFiltered", "1"}}) {
      m.put("CodeList " + list[0], () -> d.sample(API + "codes.CodeListService", "list", list[0], list[1]));
    }
    // Audit business identifiers (AuditTables.DEFS lambdas: the legacy audit triggers' lookups).
    m.put("AuditTables identifiers", () -> d.recordWhile(() -> auditIdentifiers(d)));
    // GeoExhibitA's geometry-changed probe runs only under an active audit context.
    m.put("GeoExhibitA geometry changes", () -> geometryChanges());
    return m;
  }

  /** {@code String.format(GEOMETRY_CHANGES, t.table, t.key)} for every target, as create() does. */
  private static List<Issued> geometryChanges() {
    String owner = API + "geometry.GeoExhibitA";
    try {
      Class<?> geo = Class.forName(owner);
      java.lang.reflect.Field sqlField = geo.getDeclaredField("GEOMETRY_CHANGES");
      sqlField.setAccessible(true);
      String template = (String) sqlField.get(null);
      Class<?> target = Class.forName(owner + "$Target");
      java.lang.reflect.Field table = target.getDeclaredField("table");
      java.lang.reflect.Field key = target.getDeclaredField("key");
      table.setAccessible(true);
      key.setAccessible(true);
      List<Issued> out = new ArrayList<>();
      for (Object t : target.getEnumConstants()) {
        out.add(new Issued(owner, String.format(template, table.get(t), key.get(t))));
      }
      return out;
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Calls every audit identifier lambda with rows whose every column is 1. */
  private static void auditIdentifiers(DynamicSqlDriver d) {
    try {
      Class<?> tables = Class.forName(API + "audit.AuditTables");
      java.lang.reflect.Field defs = tables.getDeclaredField("DEFS");
      defs.setAccessible(true);
      Map<String, Object> row = new HashMap<>() {
        @Override
        public Object get(Object key) {
          return 1L;
        }
      };
      Object ctx = d.record(API + "audit.AuditContext", Map.of());
      for (Object def : ((Map<?, ?>) defs.get(null)).values()) {
        java.lang.reflect.Method idAccessor = def.getClass().getDeclaredMethod("identifier");
        idAccessor.setAccessible(true);
        Object id = idAccessor.invoke(def);
        if (id == null) {
          continue;
        }
        java.lang.reflect.Method of = Class.forName(API + "audit.AuditTables$Identifier").getDeclaredMethod(
            "of", String.class, Map.class, Map.class, ctx.getClass(),
            org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate.class);
        of.setAccessible(true);
        for (String op : List.of("I", "U", "D")) {
          try {
            of.invoke(id, op, row, row, ctx, d.jdbc());
          } catch (ReflectiveOperationException | RuntimeException e) {
            // only the SQL matters
          }
        }
      }
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Object proj(DynamicSqlDriver d, String id, String dateType, String date) {
    Map<String, Object> v = new HashMap<>();
    v.put("searchProjectId", id);
    v.put("clientNumber", "00012345");
    v.put("orgUnitNo", "1");
    v.put("adminZone", "A");
    v.put("dateSearchType", dateType);
    v.put("dateFrom", date);
    v.put("dateTo", date);
    v.put("projectStatusCode", "O");
    v.put("projectTypeCode", "SU");
    v.put("totalBidPriceFrom", "1");
    v.put("totalBidPriceTo", "2");
    return d.record(PROJ_REQUEST, v);
  }

  private static Object inbox(DynamicSqlDriver d, String userType, String role, boolean preapproved,
      String sort, boolean allCriteria) {
    Map<String, Object> v = new HashMap<>();
    v.put("userType", userType);
    v.put("userRole", role);
    v.put("adminDistrictNo", 1L);
    v.put("status", "DFT");
    v.put("clientNumber", "00012345");
    v.put("clientLocnCode", "00");
    v.put("preapproved", preapproved);
    v.put("sortBy", sort);
    v.put("standardsId", 1L);
    if (allCriteria) {
      v.put("openingId", 1L);
      v.put("grid", "92J");
      v.put("letter", "J");
      v.put("square", "001");
      v.put("quad", "1");
      v.put("subQuad", "1");
      v.put("number4", "12");
      v.put("licenceNo", "A12345");
      v.put("cuttingPermitId", "01");
      v.put("timberMark", "TM1");
      v.put("cutBlockId", "1");
      v.put("licenseeOpeningId", "L1");
      v.put("xmlFileName", "a.xml");
    }
    return d.record(INBOX + "$Criteria", v);
  }

  private static Map<String, Object> openingCriteria(String dateType, boolean viewable) {
    Map<String, Object> v = new HashMap<>();
    v.put("orgUnitNo", 1L);
    v.put("clientNumber", "00012345");
    v.put("clientLocnCode", "00");
    v.put("userClientNumber", "00012345");
    v.put("p1", "92J");
    v.put("p2", "001");
    v.put("p3", "1.1");
    v.put("p4", "12");
    v.put("forestFileId", "A12345");
    v.put("licenseeOpeningId", "L1");
    v.put("cuttingPermitId", "01");
    v.put("timberMark", "TM1");
    v.put("cutBlockId", "1");
    v.put("blockStatus", "HB");
    v.put("openCategoryCode", "FTML");
    v.put("openingStatusCode", "APP");
    v.put("dateType", dateType);
    v.put("from", FROM);
    v.put("to", TO);
    v.put("includeViewable", viewable);
    v.put("sortBy", "O");
    return v;
  }

  private static Map<String, Object> standardsCriteria() {
    Map<String, Object> v = new HashMap<>();
    v.put("orgUnitNo", 1L);
    v.put("clientNumber", "00012345");
    v.put("standardsRegimeName", "A");
    v.put("fspId", 1L);
    v.put("defaultInd", "Y");
    v.put("standardsObjective", "A");
    v.put("geographicDescription", "A");
    v.put("statusCode", "APP");
    v.put("preferredSpecies", "FD");
    v.put("acceptableSpecies", "PL");
    v.put("bgcZoneCode", "IDF");
    v.put("bgcSubzoneCode", "dk");
    v.put("bgcVariant", "1");
    v.put("bgcPhase", "a");
    v.put("becSiteSeries", "01");
    v.put("becSiteType", "a");
    v.put("becSeral", "x");
    return v;
  }
}
