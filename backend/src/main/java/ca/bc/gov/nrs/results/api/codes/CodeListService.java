package ca.bc.gov.nrs.results.api.codes;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Legacy code lists, by legacy lookup code (docs/legacy/plsql-catalog.md §2.15).
 * Unfiltered lists are cached; legacy CodesManager refreshed every 5 minutes
 * (codesmanager-refresh=5), and so does the cache (see CacheConfig).
 */
@Service
public class CodeListService {

  static final Pattern NUMBER = Pattern.compile("\\s*\\d+\\s*");

  private final NamedParameterJdbcTemplate jdbc;

  public CodeListService(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Every lookup code this service answers. */
  public Set<String> lookupCodes() {
    Set<String> all = new LinkedHashSet<>(CodeListSql.UNFILTERED.keySet());
    all.addAll(FILTERED);
    all.add(FISCAL);
    all.add(ALL_ADMIN_ZONE);
    return all;
  }

  static final String FISCAL = "results.lookup.fiscalCodes";
  static final String ALL_ADMIN_ZONE = "results.lookup.allAdminZones";
  static final Set<String> FILTERED = Set.of(
      "results.lookup.adminZoneCodes", "results.lookup.silvCommTypCodesFiltered",
      "results.lookup.orgUnitFiltered", "results.lookup.frpaDisturbanceList",
      "results.lookup.getForCvrObsDate", "sil.lookup.fileStatusFiltered",
      "sil.lookup.filteredFileTypeCodes", "sil.lookup.orgUnitFiltered");

  @Cacheable(cacheNames = "codeLists", key = "#lookupCode")
  public List<CodeEntry> list(String lookupCode) {
    if (FISCAL.equals(lookupCode)) return fiscalYears(LocalDate.now());
    if (ALL_ADMIN_ZONE.equals(lookupCode)) return allAdminZones();
    String sql = CodeListSql.UNFILTERED.get(lookupCode);
    if (sql == null) {
      if (FILTERED.contains(lookupCode)) {
        throw new IllegalArgumentException("Code list " + lookupCode + " needs a filter.");
      }
      throw new IllegalArgumentException("Unknown code list " + lookupCode);
    }
    return query(sql, new MapSqlParameterSource());
  }

  /** The legacy lists that took a filter argument. Not cached (filters vary per user/opening). */
  public List<CodeEntry> list(String lookupCode, String filter) {
    switch (lookupCode) {
      case "results.lookup.adminZoneCodes": {
        // GET_ADMIN_ZONE_ORG: org_unit_no = NVL(TO_NUMBER(filter), NULL); NULL returns nothing.
        if (filter == null || filter.isBlank()) return List.of();
        return query("SELECT dist_admin_zone AS code, admin_zone_desc AS description, '1900-01-01' AS effective_date,"
                + " '9999-12-31' AS expiry_date FROM the.silv_admin_zone WHERE org_unit_no = :org ORDER BY dist_admin_zone",
            new MapSqlParameterSource("org", number(filter)));
      }
      case "results.lookup.silvCommTypCodesFiltered":
        return query("SELECT t.silv_comment_type_code AS code, t.description AS description, "
                + CodeListSql.d("t.effective_date") + " AS effective_date, " + CodeListSql.d("t.expiry_date")
                + " AS expiry_date FROM the.silv_comment_type_code t, the.silv_comment_xref x"
                + " WHERE t.silv_comment_type_code = x.silv_comment_type_code AND x.silv_comment_source_code = :src"
                + " ORDER BY t.silv_comment_type_code",
            new MapSqlParameterSource("src", filter));
      case "results.lookup.orgUnitFiltered":
        return resultsOrgUnitFiltered(filter);
      case "results.lookup.frpaDisturbanceList":
        // GET_FRPA_DISTURBANCE_LIST: DN results for the opening; treatment amount with default TO_CHAR.
        return query("SELECT TO_CHAR(activity_treatment_unit_id) AS code,"
                + " activity_treatment_unit_id||' - '||NVL(disturbance_code,'')||' - '||NVL(silv_system_code,'')"
                + "||' - '||TO_CHAR(atu_start_date,'YYYY-MM-DD')||' - '||TO_CHAR(treatment_amount) AS description,"
                + " '1900-01-01' AS effective_date, '9999-12-31' AS expiry_date FROM the.activity_treatment_unit"
                + " WHERE opening_id = :opening AND silv_base_code = 'DN' AND results_ind = 'Y'"
                + " ORDER BY activity_treatment_unit_id",
            new MapSqlParameterSource("opening", number(filter)));
      case "results.lookup.getForCvrObsDate":
        // GET_FOR_CVR_OBS_DATE: aggregate without GROUP BY always yields a row (NULL when no
        // FOREST_COVER), UNION one row per archive day, ordered as text with NULL last.
        return query("SELECT x2 AS code, x2 AS description, x3 AS effective_date, x4 AS expiry_date FROM ("
                + " SELECT MAX(TO_CHAR(update_timestamp,'YYYY-MM-DD')) x2, MAX('1900-01-01') x3, MAX('9999-12-31') x4"
                + " FROM the.forest_cover WHERE opening_id = :opening"
                + " UNION SELECT MAX(TO_CHAR(update_timestamp,'YYYY-MM-DD')), MAX('1900-01-01'), MAX('9999-12-31')"
                + " FROM the.forest_cover_archive WHERE opening_id = :opening GROUP BY TRUNC(archive_date))"
                + " ORDER BY 1",
            new MapSqlParameterSource("opening", number(filter)));
      case "sil.lookup.fileStatusFiltered":
        return query(simpleByCode(fileStatusTable(filter)), new MapSqlParameterSource());
      case "sil.lookup.filteredFileTypeCodes":
        return query(simpleByCode(fileTypeTable(filter)), new MapSqlParameterSource());
      case "sil.lookup.orgUnitFiltered":
        return silOrgUnitFiltered(filter);
      default:
        return list(lookupCode);
    }
  }

  // ── admin zones ──────────────────────────────────────────────────────

  /**
   * GET_ALL_ADMIN_ZONE (5 columns in legacy: org_unit_no, zone, desc, dates;
   * Java grouped them by org unit). Returned flat, code = "orgUnitNo|zone".
   */
  List<CodeEntry> allAdminZones() {
    return query("SELECT org_unit_no||'|'||dist_admin_zone AS code, admin_zone_desc AS description,"
            + " '1900-01-01' AS effective_date, '9999-12-31' AS expiry_date FROM the.silv_admin_zone"
            + " ORDER BY org_unit_no, dist_admin_zone",
        new MapSqlParameterSource());
  }

  // ── fiscal years ──────────────────────────────────────────────────────

  /** GET_FISCAL_CD: the current fiscal year (April–March) and the 10 before it, newest first. */
  static List<CodeEntry> fiscalYears(LocalDate today) {
    int fy0 = today.getMonthValue() >= 4 ? today.getYear() + 1 : today.getYear();
    List<CodeEntry> out = new ArrayList<>();
    for (int fy = fy0; fy > fy0 - 11; fy--) {
      out.add(new CodeEntry(Integer.toString(fy),
          "F" + fy + " - " + (fy - 1) + "-04-01 to " + fy + "-03-31", "1990-01-01", "9999-12-31"));
    }
    return out;
  }

  // ── org units ─────────────────────────────────────────────────────────

  private static final String ORG_COLS = "SELECT TO_CHAR(org_unit_no) AS code, org_unit_code||' - '||org_unit_name AS description, "
      + CodeListSql.d("effective_date") + " AS effective_date, " + CodeListSql.d("expiry_date") + " AS expiry_date"
      + " FROM the.org_unit WHERE (org_unit_no = rollup_region_no OR org_unit_no = rollup_dist_no"
      + " OR (org_unit_code LIKE 'H%' AND LENGTH(org_unit_code) = 3)) AND expiry_date > SYSDATE";

  /**
   * RESULTS_CODE_LISTS.GET_ORG_UNIT_FILTERED: a comma list of the user's org
   * unit numbers. HQ or BCTS users (or no filter) see all; regions see their
   * districts; districts see themselves; region+district is the union.
   */
  List<CodeEntry> resultsOrgUnitFiltered(String filter) {
    if (filter == null || filter.isBlank()) return query(ORG_COLS + " ORDER BY org_unit_code", new MapSqlParameterSource());
    List<Long> nos = new ArrayList<>();
    for (String tok : filter.split(",", -1)) {
      if (tok.isBlank()) continue;            // trailing comma: legacy left the slot NULL
      nos.add(number(tok));
    }
    if (nos.size() > 100) throw new IllegalArgumentException("At most 100 org units.");
    List<String> codes = nos.isEmpty() ? List.of() : jdbc.queryForList(
        "SELECT org_unit_code FROM the.org_unit WHERE org_unit_no IN (:nos)", new MapSqlParameterSource("nos", nos),
        String.class);
    if (codes.isEmpty()) return List.of();    // legacy returned an unopened cursor
    boolean h = codes.stream().anyMatch(c -> c.startsWith("H"));
    boolean t = codes.stream().anyMatch(c -> c.startsWith("T"));
    boolean r = codes.stream().anyMatch(c -> c.startsWith("R"));
    boolean d = codes.stream().anyMatch(c -> c.startsWith("D"));
    MapSqlParameterSource p = new MapSqlParameterSource("codes", codes);
    if (h || t) return query(ORG_COLS + " ORDER BY org_unit_code", p);
    if (r && d) {
      return query(ORG_COLS + " AND rollup_region_code IN (:codes) UNION " + ORG_COLS
          + " AND rollup_dist_code IN (:codes) ORDER BY 2", p);
    }
    if (r) return query(ORG_COLS + " AND rollup_region_code IN (:codes) ORDER BY org_unit_code", p);
    if (d) return query(ORG_COLS + " AND rollup_dist_code IN (:codes) ORDER BY org_unit_code", p);
    return List.of();
  }

  /** SIL_CODE_LISTS_V002.GET_ORG_UNIT_FILTERED: one org unit number. */
  List<CodeEntry> silOrgUnitFiltered(String filter) {
    if (filter == null || filter.isBlank()) return query(ORG_COLS + " ORDER BY org_unit_code", new MapSqlParameterSource());
    List<String> code = jdbc.queryForList("SELECT org_unit_code FROM the.org_unit WHERE org_unit_no = :no",
        new MapSqlParameterSource("no", number(filter)), String.class);
    if (code.isEmpty()) throw new IllegalArgumentException("Unknown org unit " + filter.trim());
    String v = code.get(0);
    if (v == null || v.startsWith("H")) return query(ORG_COLS + " ORDER BY org_unit_code", new MapSqlParameterSource());
    MapSqlParameterSource p = new MapSqlParameterSource("v", v);
    if (v.startsWith("R")) return query(ORG_COLS + " AND rollup_region_code = :v ORDER BY org_unit_code", p);
    if (v.startsWith("D")) return query(ORG_COLS + " AND rollup_dist_code = :v ORDER BY org_unit_code", p);
    return List.of();   // e.g. BCTS 'T': legacy never opened the cursor
  }

  // ── helpers ──────────────────────────────────────────────────────────

  static String fileStatusTable(String tenureType) {
    String c = tenureType == null || tenureType.isEmpty() ? "" : tenureType.substring(0, 1).toUpperCase();
    return switch (c) {
      case "T" -> "tenure_status_code";
      case "R" -> "range_tenure_status_code";
      case "F" -> "recreation_file_status_code";
      default -> "tenure_file_status_code";
    };
  }

  static String fileTypeTable(String tenureType) {
    String c = tenureType == null || tenureType.isEmpty() ? "" : tenureType.substring(0, 1).toUpperCase();
    return switch (c) {
      case "P" -> "private_mark_type_code";
      case "R" -> "range_file_type_code";
      case "T" -> "timber_file_type_code";
      case "F" -> "recreation_file_type_code";
      default -> "file_type_code";
    };
  }

  /** Each of these tables' code column is named after the table. */
  private static String simpleByCode(String table) {
    return CodeListSql.simple(table, table, "description", table);
  }

  private static long number(String s) {
    if (s == null || !NUMBER.matcher(s).matches()) {
      throw new IllegalArgumentException("Filter must be a number.");
    }
    return Long.parseLong(s.trim());
  }

  private List<CodeEntry> query(String sql, MapSqlParameterSource params) {
    return jdbc.query(sql, params, (rs, i) -> new CodeEntry(
        rs.getString("code"), rs.getString("description"), rs.getString("effective_date"), rs.getString("expiry_date")));
  }

}
