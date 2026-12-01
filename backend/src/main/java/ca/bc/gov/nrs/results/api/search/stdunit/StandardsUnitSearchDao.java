package ca.bc.gov.nrs.results.api.search.stdunit;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * RESULTS_110_STD_UNIT_SRCH.GET (nr-mof-db PACKAGE_BODIES V9.00787) as table
 * SQL. The query is assembled clause by clause as the package concatenated it,
 * so the same joins, filters, union and quirks apply; values are bind
 * variables instead of quoted literals.
 *
 * <p>Quirks kept on purpose:
 * <ul>
 *   <li>A Standards ID ignores every other criterion; the client filter then applies
 *       only to a user with a client (licensee / BCTS as client).</li>
 *   <li>The "other viewable categories" UNION is built before the category filter and
 *       is appended after the client filter, so it ignores both.</li>
 *   <li>Disturbance as date type joins {@code cut_block_open_admin} even on a Standards
 *       ID search; Regen Delay / Free Growing join milestones with an outer join that
 *       the milestone type predicate turns inner.</li>
 *   <li>A date type with a blank date compares {@code BETWEEN} NULL, which matches nothing.</li>
 *   <li>User-typed % and _ act as wildcards in the licence and licensee opening id prefixes.</li>
 *   <li>Licensee Opening ID is a case-sensitive prefix match.</li>
 * </ul>
 */
@Repository
public class StandardsUnitSearchDao {

  private final NamedParameterJdbcTemplate jdbc;

  public StandardsUnitSearchDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Criteria as the package received them (after forceFormats and the bean's
   * trimming). {@code userClientNumber} is {@code P_USER_CLIENT_NUMBER}
   * (the user's own client, "" for a ministry user without one).
   */
  record Criteria(
      Long orgUnitNo, String clientNumber, String clientLocnCode, String userClientNumber,
      String p1, String p2, String p3, String p4, String forestFileId, Long openingId,
      String licenseeOpeningId, String cuttingPermitId, String timberMark, String cutBlockId,
      String openCategoryCode, Long standardsId, BecFields bec, String dateType,
      LocalDate from, LocalDate to, boolean includeViewable, String sortBy) {}

  record Query(String sql, MapSqlParameterSource params) {}

  public long count(Criteria c) {
    Query q = build(c);
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM (" + q.sql() + ")", q.params(), Long.class);
    return n == null ? 0 : n;
  }

  public List<StandardsUnitSearchRow> page(Criteria c, int offset, int size) {
    Query q = build(c);
    String sql = "SELECT * FROM (" + q.sql() + ") ORDER BY " + orderBy(c.sortBy())
        + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";
    MapSqlParameterSource p = q.params().addValue("offset", offset).addValue("size", size);
    return jdbc.query(sql, p, (rs, i) -> new StandardsUnitSearchRow(
        str(rs, "forest_file_id"), str(rs, "cutting_permit_id"), str(rs, "timber_mk"), str(rs, "cut_block_id"),
        str(rs, "opening_disp"), str(rs, "opening_number"), lng(rs, "standards_regime_id"),
        str(rs, "standards_unit_id"), str(rs, "stocking_layer_cd"), rs.getBigDecimal("net_area"),
        rs.getBigDecimal("regen_delay_offset_yrs"), rs.getBigDecimal("free_growing_early_offset_yrs"),
        rs.getBigDecimal("late_offset_years"), rs.getBigDecimal("target_stocking"),
        rs.getBigDecimal("min_stocking_standard"), str(rs, "silv_tree_species_cd"), str(rs, "open_category_cd"),
        lng(rs, "opening_id")));
  }

  /**
   * Legacy {@code ORDER BY 5} (opening) or {@code ORDER BY 1} (licence); the
   * remaining keys are added only so paging is stable.
   */
  static String orderBy(String sortBy) {
    String rest = "opening_id, standards_unit_id, stocking_layer_cd, forest_file_id, cutting_permit_id, timber_mk,"
        + " cut_block_id";
    return "L".equals(sortBy) ? "forest_file_id, opening_disp, " + rest : "opening_disp, " + rest;
  }

  /** The package's query, without its ORDER BY (applied by the caller around the union). */
  static Query build(Criteria c) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    String select = "SELECT DISTINCT prime.forest_file_id, prime.cutting_permit_id, prime.timber_mark timber_mk,"
        + " prime.cut_block_id,"
        + " LPAD(op.mapsheet_grid,3)||op.mapsheet_letter||' '||LPAD(op.mapsheet_square,3,0)||' '||op.mapsheet_quad"
        + "||DECODE(op.mapsheet_quad, NULL, NULL, '.')||op.mapsheet_sub_quad||' '||op.opening_number opening_disp,"
        + " op.opening_number, su.standards_regime_id, su.standards_unit_id, sl.stocking_layer_code stocking_layer_cd,"
        + " su.net_area, rg.late_offset_years regen_delay_offset_yrs, fg.early_offset_years free_growing_early_offset_yrs,"
        + " fg.late_offset_years, sl.target_stocking, sl.min_stocking_standard,"
        // THE.RESULTS_PREFERRED_SPECIES_PAIR, as SQL (no legacy PL/SQL; the app user has no grant on it):
        // the layer's first two preferred species, comma-separated, in the order the cursor read them.
        + " (SELECT LISTAGG(p.code, ', ') WITHIN GROUP (ORDER BY p.rn) FROM (SELECT sls.silv_tree_species_code code,"
        + " ROWNUM rn FROM the.stocking_layer_species sls WHERE sls.stocking_layer_id = sl.stocking_layer_id"
        + " AND sls.preferred_ind = 'Y' AND ROWNUM <= 2) p) silv_tree_species_cd,"
        + " op.open_category_code open_category_cd, su.opening_id";

    // * START: JOINS (criteria applied later)
    StringBuilder from = new StringBuilder(" FROM the.opening op, the.cut_block_open_admin prime,"
        + " the.stocking_standard_unit su, the.stocking_layer sl, the.stocking_milestone fg, the.stocking_milestone rg");
    StringBuilder where = new StringBuilder(" WHERE prime.opening_id = op.opening_id"
        + " AND prime.opening_prime_licence_ind = 'Y'"
        + " AND su.opening_id = op.opening_id"
        + " AND su.stocking_standard_unit_id = sl.stocking_standard_unit_id(+)"
        + " AND fg.stocking_standard_unit_id(+) = su.stocking_standard_unit_id"
        + " AND fg.silv_milestone_type_code(+) = 'FG'"
        + " AND rg.stocking_standard_unit_id(+) = su.stocking_standard_unit_id"
        + " AND rg.silv_milestone_type_code(+) = 'RG'");

    boolean standardsSearch = c.standardsId() != null;
    // add cboa if client or tenure information queried, or the Disturbance date filter
    if (anyNotEmpty(c.userClientNumber(), c.clientNumber(), c.forestFileId(), c.cuttingPermitId(), c.timberMark(),
        c.cutBlockId()) || "D".equals(c.dateType())) {
      from.append(", the.cut_block_open_admin cboa");
      where.append(" AND cboa.opening_id = op.opening_id");
      // always needed when the user is a client; not when a ministry user searches on standards id
      if (notEmpty(c.userClientNumber()) || (notEmpty(c.clientNumber()) && !standardsSearch)) {
        from.append(", the.forest_file_client ffca, the.cut_block_client cbco, the.cut_block_client cbcr");
        where.append(" AND cbcr.cut_block_client_type_code(+) = 'R' AND cbcr.cb_skey(+) = cboa.cb_skey"
            + " AND cbco.cut_block_client_type_code(+) = 'O' AND cbco.cb_skey(+) = cboa.cb_skey"
            + " AND ffca.forest_file_client_type_code(+) = 'A' AND ffca.forest_file_id(+) = cboa.forest_file_id");
      }
    }
    if (!standardsSearch) {
      if (c.bec().anyEntered()) {
        from.append(", the.stocking_ecology se");
        where.append(" AND su.stocking_standard_unit_id = se.stocking_standard_unit_id");
      }
      if ("RD".equals(c.dateType()) || "FG".equals(c.dateType())) {
        from.append(", the.stocking_milestone sm");
        where.append(" AND su.stocking_standard_unit_id = sm.stocking_standard_unit_id(+)");
      }
    }
    // * END: JOINS

    String union = "";
    if (standardsSearch) {
      where.append(" AND su.standards_regime_id = :standardsId");
      p.addValue("standardsId", c.standardsId());
    } else {
      if (c.orgUnitNo() != null) {
        where.append(" AND op.admin_district_no = :orgUnitNo");
        p.addValue("orgUnitNo", c.orgUnitNo());
      }
      if (notEmpty(c.p1())) {
        // Results_Parse_Openings: all but the last character is the grid, the last is the letter.
        String p1 = c.p1();
        String grid = p1.length() > 1 ? p1.substring(0, p1.length() - 1) : p1;
        String letter = p1.length() > 1 ? p1.substring(p1.length() - 1) : null;
        where.append(" AND op.mapsheet_grid = LPAD(:grid, 3) AND op.mapsheet_letter = :letter");
        p.addValue("grid", grid).addValue("letter", letter);
      }
      eq(where, p, "op.mapsheet_square", "square", c.p2());
      if (notEmpty(c.p3())) {
        String p3 = c.p3();
        where.append(" AND op.mapsheet_quad = :quad AND op.mapsheet_sub_quad = :subQuad");
        p.addValue("quad", p3.substring(0, 1)).addValue("subQuad", p3.substring(p3.length() - 1));
      }
      if (notEmpty(c.p4())) {
        where.append(" AND TRIM(op.opening_number) = TRIM(LPAD(:openingNumber, 4))");
        p.addValue("openingNumber", c.p4());
      }
      if (notEmpty(c.forestFileId())) {
        where.append(" AND cboa.forest_file_id LIKE :forestFileId");
        p.addValue("forestFileId", c.forestFileId() + "%");
      }
      if (c.openingId() != null) {
        where.append(" AND op.opening_id = :openingId");
        p.addValue("openingId", c.openingId());
      }
      if (notEmpty(c.licenseeOpeningId())) {
        where.append(" AND op.licensee_opening_id LIKE :licenseeOpeningId");
        p.addValue("licenseeOpeningId", c.licenseeOpeningId() + "%");
      }
      eq(where, p, "cboa.cutting_permit_id", "cp", c.cuttingPermitId());
      eq(where, p, "cboa.timber_mark", "timberMark", c.timberMark());
      eq(where, p, "cboa.cut_block_id", "block", c.cutBlockId());
      // (The package repeats the standards id test here; it can never be true in this branch.)
      BecFields b = c.bec();
      eq(where, p, "se.bgc_zone_code", "bgcZone", b.bgcZoneCode());
      eq(where, p, "se.bgc_subzone_code", "bgcSubzone", b.bgcSubzoneCode());
      eq(where, p, "se.bgc_variant", "bgcVariant", b.bgcVariant());
      eq(where, p, "se.bgc_phase", "bgcPhase", b.bgcPhase());
      eq(where, p, "se.bec_site_series", "siteSeries", b.becSiteSeriesCd());
      eq(where, p, "se.bec_site_type", "siteType", b.becSiteSeriesPhaseCd());
      eq(where, p, "se.bec_seral", "seral", b.becSeral());
      switch (c.dateType()) {
        case "D" -> {
          where.append(" AND cboa.disturbance_start_date BETWEEN :from AND :to");
          dates(p, c);
        }
        case "RD" -> {
          where.append(" AND sm.silv_milestone_type_code = 'RG' AND sm.due_late_date BETWEEN :from AND :to");
          dates(p, c);
        }
        case "FG" -> {
          where.append(" AND sm.silv_milestone_type_code = 'FG'"
              + " AND ((sm.due_early_date BETWEEN :from AND :to) OR (sm.due_late_date BETWEEN :from AND :to))");
          dates(p, c);
        }
        default -> { }
      }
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

    // Client WHERE, built separately as legacy did.
    StringBuilder whereClient = new StringBuilder();
    if (notEmpty(c.clientNumber())) {
      whereClient.append(" AND ffca.client_number(+) = :client AND cbco.client_number(+) = :client"
          + " AND cbcr.client_number(+) = :client"
          + " AND COALESCE(cbcr.client_number, cbco.client_number, ffca.client_number) = :client");
      p.addValue("client", c.clientNumber());
      if (notEmpty(c.clientLocnCode())) {
        whereClient.append(" AND ffca.client_locn_code(+) = :locn AND cbco.client_locn_code(+) = :locn"
            + " AND cbcr.client_locn_code(+) = :locn"
            + " AND COALESCE(cbcr.client_locn_code, cbco.client_locn_code, ffca.client_locn_code) = :locn");
        p.addValue("locn", c.clientLocnCode());
      }
    }

    // Always for a user with a client; for others only without a standards id.
    boolean applyClient = notEmpty(c.userClientNumber()) || !standardsSearch;
    String sql = select + from + where + (applyClient ? whereClient : "") + union;
    return new Query(sql, p);
  }

  private static void dates(MapSqlParameterSource p, Criteria c) {
    // Sil_Date_Conversion.convert_to_date(''): NULL, so BETWEEN matches nothing.
    p.addValue("from", c.from() == null ? null : Date.valueOf(c.from()));
    p.addValue("to", c.to() == null ? null : Date.valueOf(c.to()));
  }

  private static void eq(StringBuilder where, MapSqlParameterSource p, String column, String name, String value) {
    if (notEmpty(value)) {
      where.append(" AND ").append(column).append(" = :").append(name);
      p.addValue(name, value);
    }
  }

  private static String str(ResultSet rs, String col) throws SQLException {
    String s = rs.getString(col);
    return s == null ? "" : s.trim();
  }

  private static Long lng(ResultSet rs, String col) throws SQLException {
    BigDecimal d = rs.getBigDecimal(col);
    return d == null ? null : d.longValue();
  }

  /** PL/SQL IS NOT NULL: '' is NULL. */
  private static boolean notEmpty(String s) {
    return s != null && !s.isEmpty();
  }

  private static boolean anyNotEmpty(String... values) {
    for (String v : values) if (notEmpty(v)) return true;
    return false;
  }
}
