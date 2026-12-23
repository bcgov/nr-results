package ca.bc.gov.nrs.results.api.search.opening;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * RESULTS_56_OPEN_TEN_SRCH_V002.GET as table SQL. The query is assembled
 * clause for clause as the package concatenated it, so the same joins,
 * filters, unions and their quirks apply; values are bind variables instead
 * of concatenated literals.
 *
 * <p>Quirks kept on purpose (docs/legacy/screens.md SIL56; package source in
 * nr-mof-db PACKAGE_BODIES/V9.00842):
 * <ul>
 *   <li>The "other viewable categories" UNION ignores the category and client filters.</li>
 *   <li>A Regen Delay / Free Growing date type joins milestones even on an Opening ID
 *       search, which keeps only openings that have milestones.</li>
 *   <li>An Opening ID search also returns a stub row for a deleted opening.</li>
 *   <li>User-typed % and _ act as wildcards in the LIKE criteria.</li>
 * </ul>
 */
@Repository
public class OpeningSearchDao {

  static final String COLUMNS = "forest_file_id, cutting_permit_id, timber_mark, cut_block_id, opening,"
      + " disturbance_gross_area, open_category_code, opening_status_code, amendment_ind, opening_id,"
      + " licensee_opening_id";

  /** Strict allowlist of frontend sort keys to outer-query column names across all 11 data columns. */
  static final Map<String, String> SORT_COLUMNS = Map.ofEntries(
      Map.entry("openingId", "opening_id"),
      Map.entry("openingStatusCode", "opening_status_code"),
      Map.entry("forestFileId", "forest_file_id"),
      Map.entry("cutBlockId", "cut_block_id"),
      Map.entry("timberMark", "timber_mark"),
      Map.entry("cuttingPermitId", "cutting_permit_id"),
      Map.entry("opening", "opening"),
      Map.entry("disturbanceGrossArea", "disturbance_gross_area"),
      Map.entry("openCategoryCode", "open_category_code"),
      Map.entry("amendmentInd", "amendment_ind"),
      Map.entry("licenseeOpeningId", "licensee_opening_id"));

  private final NamedParameterJdbcTemplate jdbc;

  public OpeningSearchDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Criteria after forceFormats, with the user's client (licensees only) applied. */
  record Criteria(
      Long orgUnitNo, String clientNumber, String clientLocnCode, String userClientNumber,
      String p1, String p2, String p3, String p4, String forestFileId, Long openingId,
      String licenseeOpeningId, String cuttingPermitId, String timberMark, String cutBlockId,
      String blockStatus, String openCategoryCode, String openingStatusCode, String dateType,
      LocalDate from, LocalDate to, boolean includeViewable, String sortBy,
      String sortField, String sortDir) {

    Criteria(
        Long orgUnitNo, String clientNumber, String clientLocnCode, String userClientNumber,
        String p1, String p2, String p3, String p4, String forestFileId, Long openingId,
        String licenseeOpeningId, String cuttingPermitId, String timberMark, String cutBlockId,
        String blockStatus, String openCategoryCode, String openingStatusCode, String dateType,
        LocalDate from, LocalDate to, boolean includeViewable, String sortBy) {
      this(orgUnitNo, clientNumber, clientLocnCode, userClientNumber, p1, p2, p3, p4, forestFileId, openingId,
          licenseeOpeningId, cuttingPermitId, timberMark, cutBlockId, blockStatus, openCategoryCode,
          openingStatusCode, dateType, from, to, includeViewable, sortBy, "", "");
    }
  }

  record Query(String sql, MapSqlParameterSource params) {}

  public long count(Criteria c) {
    Query q = build(c);
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM (" + q.sql() + ")", q.params(), Long.class);
    return n == null ? 0 : n;
  }

  public List<OpeningSearchRow> page(Criteria c, int offset, int size) {
    Query q = build(c);
    String sql = "SELECT " + COLUMNS + " FROM (" + q.sql() + ") ORDER BY " + orderBy(c)
        + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";
    MapSqlParameterSource p = q.params().addValue("offset", offset).addValue("size", size);
    return jdbc.query(sql, p, (rs, i) -> new OpeningSearchRow(
        rs.getString("forest_file_id"), rs.getString("cutting_permit_id"), rs.getString("timber_mark"),
        rs.getString("cut_block_id"), rs.getString("opening"), rs.getBigDecimal("disturbance_gross_area"),
        rs.getString("open_category_code"), rs.getString("opening_status_code"), rs.getString("amendment_ind"),
        rs.getObject("opening_id") == null ? null : rs.getLong("opening_id"), rs.getString("licensee_opening_id")));
  }

  /**
   * Builds a safe ORDER BY clause from the allowlisted sortField and sortDir, keeping
   * legacy sortBy ("O" opening / "L" licence) as fallback and opening_id as stable tie-breaker.
   */
  static String orderBy(Criteria c) {
    String col = c.sortField() == null ? null : SORT_COLUMNS.get(c.sortField());
    if (col == null) {
      return "L".equals(c.sortBy()) ? "forest_file_id ASC, opening_id ASC" : "opening ASC, opening_id ASC";
    }
    String dir = "DESC".equalsIgnoreCase(c.sortDir()) ? "DESC" : "ASC";
    return "opening_id".equals(col) ? "opening_id " + dir : col + " " + dir + ", opening_id ASC";
  }

  /** The package's query, without its ORDER BY (applied by the caller around the union). */
  static Query build(Criteria c) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    String select = "SELECT DISTINCT prime.forest_file_id, prime.cutting_permit_id, prime.timber_mark, prime.cut_block_id,"
        + " LPAD(op.mapsheet_grid,3)||op.mapsheet_letter||' '||LPAD(op.mapsheet_square,3,0)||' '||op.mapsheet_quad"
        + "||DECODE(op.mapsheet_quad, NULL, NULL, '.')||op.mapsheet_sub_quad||' '||op.opening_number AS opening,"
        + " prime.disturbance_gross_area, op.open_category_code, op.opening_status_code, op.amendment_ind,"
        + " op.opening_id, op.licensee_opening_id";
    StringBuilder from = new StringBuilder(" FROM the.opening op, the.cut_block_open_admin prime");
    StringBuilder where = new StringBuilder(
        " WHERE prime.opening_id = op.opening_id AND prime.opening_prime_licence_ind = 'Y'");

    boolean openingIdSearch = c.openingId() != null;
    // add cboa if client or tenure information queried, or the Disturbance date filter
    if (anyNotBlank(c.userClientNumber(), c.clientNumber(), c.forestFileId(), c.cuttingPermitId(), c.timberMark(),
        c.cutBlockId(), c.blockStatus()) || "Disturbance".equals(c.dateType())) {
      from.append(", the.cut_block_open_admin cboa");
      where.append(" AND cboa.opening_id = op.opening_id");
      if (notBlank(c.userClientNumber()) || (notBlank(c.clientNumber()) && !openingIdSearch)) {
        from.append(", the.forest_file_client ffca, the.cut_block_client cbco, the.cut_block_client cbcr");
        where.append(" AND cbcr.cut_block_client_type_code(+) = 'R' AND cbcr.cb_skey(+) = cboa.cb_skey"
            + " AND cbco.cut_block_client_type_code(+) = 'O' AND cbco.cb_skey(+) = cboa.cb_skey"
            + " AND ffca.forest_file_client_type_code(+) = 'A' AND ffca.forest_file_id(+) = cboa.forest_file_id");
      }
      if (notBlank(c.blockStatus()) && !openingIdSearch) {
        from.append(", the.cut_block cb");
        where.append(" AND cb.cb_skey = cboa.cb_skey");
      }
    }
    if ("Regen Delay".equals(c.dateType()) || "Free Growing".equals(c.dateType())) {
      from.append(", the.stocking_milestone sm, the.stocking_standard_unit ssu");
      where.append(" AND ssu.opening_id = op.opening_id AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id");
    }

    if (openingIdSearch) {
      where.append(" AND op.opening_id = :openingId");
      p.addValue("openingId", c.openingId());
    } else {
      if (c.orgUnitNo() != null) {
        where.append(" AND op.admin_district_no = :orgUnitNo");
        p.addValue("orgUnitNo", c.orgUnitNo());
      }
      eq(where, p, "cb.block_status_st", "blockStatus", c.blockStatus());
      eq(where, p, "op.opening_status_code", "openingStatus", c.openingStatusCode());
      String p1 = c.p1();
      eq(where, p, "op.mapsheet_grid", "grid", substr(p1, 0, 3));
      eq(where, p, "op.mapsheet_letter", "letter", p1.isEmpty() ? "" : p1.substring(p1.length() - 1));
      eq(where, p, "op.mapsheet_square", "square", c.p2());
      String p3 = c.p3();
      eq(where, p, "op.mapsheet_quad", "quad", substr(p3, 0, 1));
      eq(where, p, "op.mapsheet_sub_quad", "subQuad", p3.isEmpty() ? "" : p3.substring(p3.length() - 1));
      eq(where, p, "op.opening_number", "openingNumber", c.p4());
      if (notBlank(c.forestFileId())) {
        where.append(" AND cboa.forest_file_id LIKE :forestFileId");
        p.addValue("forestFileId", c.forestFileId().toUpperCase() + "%");
      }
      eq(where, p, "cboa.cutting_permit_id", "cp", c.cuttingPermitId());
      eq(where, p, "cboa.timber_mark", "timberMark", c.timberMark());
      if (notBlank(c.cutBlockId())) {
        where.append(" AND cboa.cut_block_id LIKE :cutBlockId");
        p.addValue("cutBlockId", "%" + c.cutBlockId().toUpperCase() + "%");
      }
      if (notBlank(c.licenseeOpeningId())) {
        where.append(" AND UPPER(op.licensee_opening_id) LIKE :licenseeOpeningId");
        p.addValue("licenseeOpeningId", "%" + c.licenseeOpeningId().toUpperCase() + "%");
      }
      switch (c.dateType()) {
        case "Disturbance" -> {
          where.append(" AND (cboa.disturbance_start_date BETWEEN :from AND :to)");
          dates(p, c);
        }
        case "Regen Delay" -> {
          where.append(" AND sm.due_late_date IS NOT NULL AND sm.silv_milestone_type_code = 'RG'"
              + " AND sm.due_late_date BETWEEN :from AND :to");
          dates(p, c);
        }
        case "Free Growing" -> {
          where.append(" AND sm.silv_milestone_type_code = 'FG' AND ((sm.due_early_date BETWEEN :from AND :to)"
              + " OR (sm.due_late_date BETWEEN :from AND :to))");
          dates(p, c);
        }
        case "Update" -> {
          where.append(" AND (op.update_timestamp BETWEEN :fromTs AND :toTs)");
          p.addValue("fromTs", c.from() == null ? null : Timestamp.valueOf(c.from().atStartOfDay()));
          p.addValue("toTs", c.to() == null ? null : Timestamp.valueOf(c.to().atTime(23, 59, 59)));
        }
        default -> { }
      }
    }

    // Client WHERE, built separately as legacy did (it may apply to only part of the query).
    StringBuilder whereClient = new StringBuilder();
    if (notBlank(c.clientNumber())) {
      whereClient.append(" AND ffca.client_number(+) = :client AND cbco.client_number(+) = :client"
          + " AND cbcr.client_number(+) = :client"
          + " AND COALESCE(cbcr.client_number, cbco.client_number, ffca.client_number) = :client");
      p.addValue("client", c.clientNumber());
      if (notBlank(c.clientLocnCode())) {
        whereClient.append(" AND ffca.client_locn_code(+) = :locn AND cbco.client_locn_code(+) = :locn"
            + " AND cbcr.client_locn_code(+) = :locn"
            + " AND COALESCE(cbcr.client_locn_code, cbco.client_locn_code, ffca.client_locn_code) = :locn");
        p.addValue("locn", c.clientLocnCode());
      }
    }

    String union = "";
    if (openingIdSearch) {
      union = " UNION SELECT NULL, NULL, NULL, NULL, NULL, 0, NULL, NULL, NULL, rae.opening_id, NULL"
          + " FROM the.results_audit_event rae WHERE rae.opening_id = :openingId"
          + " AND rae.results_audit_action_code = 'DEL' AND rae.description LIKE 'Opening is deleted%'";
    } else {
      if (c.includeViewable()) {
        // Built BEFORE the category filter is added, and without the client WHERE: legacy quirk.
        union = " UNION " + select + from + where
            + " AND EXISTS (SELECT 1 FROM the.open_viewable_category ovc"
            + " WHERE ovc.open_category_code = op.open_category_code"
            + " AND ((op.opening_status_code = ovc.opening_status_code AND ovc.viewable_ind = 'Y')"
            + " OR (ovc.opening_status_code IS NULL AND ovc.viewable_ind = 'Y')))";
      }
      eq(where, p, "op.open_category_code", "category", c.openCategoryCode());
    }

    boolean applyClient = notBlank(c.userClientNumber()) || !openingIdSearch;
    String sql = select + from + where + (applyClient ? whereClient : "") + union;
    return new Query(sql, p);
  }

  private static void dates(MapSqlParameterSource p, Criteria c) {
    p.addValue("from", c.from() == null ? null : Date.valueOf(c.from()));
    p.addValue("to", c.to() == null ? null : Date.valueOf(c.to()));
  }

  private static void eq(StringBuilder where, MapSqlParameterSource p, String column, String name, String value) {
    if (notBlank(value)) {
      where.append(" AND ").append(column).append(" = :").append(name);
      p.addValue(name, value);
    }
  }

  /** SUBSTR(s, start+1, len): Oracle NULL for ''. */
  private static String substr(String s, int start, int len) {
    if (s == null || s.length() <= start) return "";
    return s.substring(start, Math.min(s.length(), start + len));
  }

  /** PL/SQL IS NOT NULL: '' is NULL; spaces are a value. */
  private static boolean notBlank(String s) {
    return s != null && !s.isEmpty();
  }

  private static boolean anyNotBlank(String... values) {
    for (String v : values) if (notBlank(v)) return true;
    return false;
  }
}
