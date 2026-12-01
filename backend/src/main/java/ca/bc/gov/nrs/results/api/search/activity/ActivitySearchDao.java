package ca.bc.gov.nrs.results.api.search.activity;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * RESULTS_105_ACTIVITY_SEARCH.GET as table SQL (nr-mof-db PACKAGE_BODIES
 * V9.00784__RESULTS_105_ACTIVITY_SEARCH.sql). The query is assembled clause
 * for clause as the package concatenated it, so the same joins, filters,
 * union and their quirks apply; values are bind variables instead of
 * concatenated literals (quoted literals bind as text, unquoted as numbers, so
 * Oracle compares them the same way).
 *
 * <p>Quirks kept on purpose:
 * <ul>
 *   <li>The "other viewable categories" UNION is built before the client and category filters, so it
 *       ignores both (lines 296-332).</li>
 *   <li>Licensee Opening ID is upper-cased by the form but matched case-sensitively (line 246).</li>
 *   <li>Technique and method match the actual codes for results rows and the planned codes otherwise.</li>
 *   <li>The date range applies to completion, planned or either date by Results Indicator; a missing end
 *       defaults to 1900-01-01 / 9999-12-31.</li>
 *   <li>A partial Project ID compares the missing pieces with NULL, so nothing matches.</li>
 *   <li>User-typed % and _ act as wildcards in the LIKE criteria.</li>
 *   <li>The opening display always has the "." between quadrant and sub-quadrant (SIL56 omits it).</li>
 * </ul>
 */
@Repository
public class ActivitySearchDao {

  static final String COLUMNS = "opening_disp, forest_file_id, cutting_permit_id, timber_mark, cut_block_id,"
      + " activity_treatment_unit_id, silv_base_code, silv_technique_code, silv_method_code, fia_project_id,"
      + " open_category_code, opening_id, silviculture_project_id, revision_count, project_id,"
      + " silv_project_status_code, completion_date, results_ind, dist_admin_zone, silv_fund_srce_code";

  static final LocalDate MIN_DATE = LocalDate.of(1900, 1, 1);
  static final LocalDate MAX_DATE = LocalDate.of(9999, 12, 31);

  private final NamedParameterJdbcTemplate jdbc;

  public ActivitySearchDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Criteria after forceFormats, as the package received them. Blank strings
   * are "not given" (Oracle treats '' as NULL); whitespace counts as given.
   *
   * @param clientNumber already NVL(p_client_number, p_user_client_number)
   * @param projectFiscalYear the numeric year piece of the Project ID, or null when absent
   */
  record Criteria(
      Long orgUnit, String distAdminZone, String clientNumber, String clientLocnCode, boolean userClient,
      String silvBaseCode, String silvTechniqueCode, String silvMethodCode, String projectId,
      Long projectFiscalYear, LocalDate dateFrom, LocalDate dateTo, String activityStatusInd, String resultsInd,
      String p1, String p2, String p3, String p4, String licenseNo, String openingId, String licenseeOpeningId,
      String cuttingPermit, String timberMark, String actFundSrceCode, String cutBlockId, String fiaProjectId,
      String openCategoryCode, boolean includeViewable, Long silvicultureProjectId, String sort) {}

  record Query(String sql, MapSqlParameterSource params) {}

  public long count(Criteria c) {
    Query q = build(c);
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM (" + q.sql() + ")", q.params(), Long.class);
    return n == null ? 0 : n;
  }

  public List<ActivitySearchRow> page(Criteria c, int offset, int size) {
    Query q = build(c);
    String sql = "SELECT " + COLUMNS + " FROM (" + q.sql() + ") ORDER BY " + orderBy(c.sort())
        + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";
    MapSqlParameterSource p = q.params().addValue("offset", offset).addValue("size", size);
    return jdbc.query(sql, p, (rs, i) -> new ActivitySearchRow(
        rs.getString("opening_disp"), rs.getString("forest_file_id"), rs.getString("cutting_permit_id"),
        rs.getString("timber_mark"), rs.getString("cut_block_id"), longOrNull(rs, "activity_treatment_unit_id"),
        rs.getString("silv_base_code"), rs.getString("silv_technique_code"), rs.getString("silv_method_code"),
        rs.getString("fia_project_id"), rs.getString("open_category_code"), longOrNull(rs, "opening_id"),
        longOrNull(rs, "silviculture_project_id"), longOrNull(rs, "revision_count"), rs.getString("project_id"),
        rs.getString("silv_project_status_code"), rs.getString("completion_date"), rs.getString("results_ind"),
        rs.getString("dist_admin_zone"), rs.getString("silv_fund_srce_code")));
  }

  /** Legacy ORDER BY 1 for 'O', otherwise ORDER BY 2; the ATU id is added only so paging is stable. */
  static String orderBy(String sort) {
    return "O".equals(sort) ? "opening_disp, activity_treatment_unit_id" : "forest_file_id, activity_treatment_unit_id";
  }

  /** The package's query, without its ORDER BY (applied by the caller around the union). */
  static Query build(Criteria c) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    String select = "SELECT DISTINCT LPAD(op.mapsheet_grid,3)||op.mapsheet_letter||' '||LPAD(op.mapsheet_square,3,0)"
        + "||' '||op.mapsheet_quad||'.'||op.mapsheet_sub_quad||' '||op.opening_number opening_disp,"
        + " prime.forest_file_id, prime.cutting_permit_id, prime.timber_mark, prime.cut_block_id,"
        + " atu.activity_treatment_unit_id, atu.silv_base_code,"
        + " DECODE(atu.results_ind,'Y',atu.silv_technique_code,atu.plan_silv_technique_code) silv_technique_code,"
        + " DECODE(atu.results_ind,'Y',atu.silv_method_code,atu.plan_silv_method_code) silv_method_code,"
        + " atu.fia_project_id, op.open_category_code, op.opening_id, p.silviculture_project_id, p.revision_count,"
        // results_silviculture_project.build_project_id(base, fiscal_year, org_unit_code, sequence), inlined
        + " CASE WHEN p.silv_base_code IS NOT NULL AND p.fiscal_year IS NOT NULL AND po.org_unit_code IS NOT NULL"
        + " AND p.project_sequence IS NOT NULL"
        + " THEN p.silv_base_code||TO_CHAR(p.fiscal_year)||po.org_unit_code||p.project_sequence END project_id,"
        + " p.silv_project_status_code,"
        // sil_date_conversion.convert_to_char(date) = TO_CHAR(date, 'YYYY-MM-DD')
        + " TO_CHAR(NVL(atu.atu_completion_date,atu.planned_date),'YYYY-MM-DD') completion_date,"
        + " atu.results_ind, op.dist_admin_zone,"
        + " NVL(atu.silv_fund_srce_code,atu.plan_silv_fund_srce_code) silv_fund_srce_code";

    String from;
    StringBuilder where;
    if (c.userClient() || given(c.clientNumber())) {
      // search on client
      from = " FROM the.opening op, the.activity_treatment_unit atu, the.silviculture_project p, the.org_unit po,"
          + " the.cut_block_open_admin prime, the.cut_block_open_admin cboa, the.forest_file_client ffca,"
          + " the.cut_block_client cbco, the.cut_block_client cbcr";
      where = new StringBuilder(" WHERE op.opening_id = atu.opening_id"
          + " AND p.silviculture_project_id(+) = atu.silviculture_project_id AND po.org_unit_no(+) = p.org_unit_no"
          + " AND cboa.opening_id = op.opening_id AND prime.opening_id = op.opening_id"
          + " AND prime.opening_prime_licence_ind = 'Y'"
          + " AND cbcr.cut_block_client_type_code(+) = 'R' AND cbcr.cb_skey(+) = cboa.cb_skey"
          + " AND cbco.cut_block_client_type_code(+) = 'O' AND cbco.cb_skey(+) = cboa.cb_skey"
          + " AND ffca.forest_file_client_type_code(+) = 'A' AND ffca.forest_file_id(+) = cboa.forest_file_id");
    } else if (given(c.licenseNo()) || given(c.cuttingPermit()) || given(c.timberMark()) || given(c.cutBlockId())) {
      // non-client search on tenure
      from = " FROM the.opening op, the.activity_treatment_unit atu, the.silviculture_project p, the.org_unit po,"
          + " the.cut_block_open_admin prime, the.cut_block_open_admin cboa";
      where = new StringBuilder(" WHERE op.opening_id = atu.opening_id"
          + " AND p.silviculture_project_id(+) = atu.silviculture_project_id AND po.org_unit_no(+) = p.org_unit_no"
          + " AND cboa.opening_id = op.opening_id AND prime.opening_id = op.opening_id"
          + " AND prime.opening_prime_licence_ind = 'Y'");
    } else {
      from = " FROM the.opening op, the.silviculture_project p, the.org_unit po, the.activity_treatment_unit atu,"
          + " the.cut_block_open_admin prime";
      where = new StringBuilder(" WHERE op.opening_id = atu.opening_id"
          + " AND p.silviculture_project_id(+) = atu.silviculture_project_id AND po.org_unit_no(+) = p.org_unit_no"
          + " AND prime.opening_id = op.opening_id AND prime.opening_prime_licence_ind = 'Y'");
    }

    if (c.orgUnit() != null) {
      where.append(" AND op.admin_district_no = :orgUnit AND atu.org_unit_no = :orgUnit");
      p.addValue("orgUnit", c.orgUnit());
      if (given(c.distAdminZone())) {
        where.append(" AND op.dist_admin_zone = :adminZone");
        p.addValue("adminZone", c.distAdminZone());
      }
    }
    if (given(c.silvBaseCode())) {
      where.append(" AND atu.silv_base_code = :base");
      p.addValue("base", c.silvBaseCode());
    }
    if (given(c.silvTechniqueCode())) {
      where.append(" AND ((atu.results_ind = 'Y' AND atu.silv_technique_code = :technique)"
          + " OR (atu.results_ind <> 'Y' AND atu.plan_silv_technique_code = :technique))");
      p.addValue("technique", c.silvTechniqueCode());
    }
    if (given(c.silvMethodCode())) {
      where.append(" AND ((atu.results_ind = 'Y' AND atu.silv_method_code = :method)"
          + " OR (atu.results_ind <> 'Y' AND atu.plan_silv_method_code = :method))");
      p.addValue("method", c.silvMethodCode());
    }

    if (c.dateFrom() != null || c.dateTo() != null) {
      p.addValue("dateFrom", Date.valueOf(c.dateFrom() == null ? MIN_DATE : c.dateFrom()));
      p.addValue("dateTo", Date.valueOf(c.dateTo() == null ? MAX_DATE : c.dateTo()));
      if ("R".equals(c.resultsInd())) {
        where.append(" AND atu.atu_completion_date BETWEEN :dateFrom AND :dateTo");
      } else if ("P".equals(c.resultsInd())) {
        where.append(" AND atu.planned_date BETWEEN :dateFrom AND :dateTo");
      } else {
        where.append(" AND (atu.atu_completion_date BETWEEN :dateFrom AND :dateTo"
            + " OR atu.planned_date BETWEEN :dateFrom AND :dateTo)");
      }
    }

    if ("R".equals(c.resultsInd())) {
      where.append(" AND atu.results_ind = 'Y'");
    } else if ("P".equals(c.resultsInd())) {
      where.append(" AND atu.results_ind = 'N'");
    }

    if ("U".equals(c.activityStatusInd())) {
      where.append(" AND atu.silviculture_project_id IS NULL");
    } else if ("A".equals(c.activityStatusInd())) {
      where.append(" AND atu.silviculture_project_id IS NOT NULL");
    }

    // results_parse_openings: the last character is the letter, the rest the grid.
    if (given(c.p1())) {
      String p1 = c.p1();
      String grid = p1.length() > 1 ? p1.substring(0, p1.length() - 1) : p1;
      String letter = p1.length() > 1 ? p1.substring(p1.length() - 1) : null;
      where.append(" AND op.mapsheet_grid = LPAD(:grid, 3) AND op.mapsheet_letter = :letter");
      p.addValue("grid", grid).addValue("letter", letter);
    }
    if (given(c.p2())) {
      where.append(" AND op.mapsheet_square = :square");
      p.addValue("square", c.p2());
    }
    if (given(c.p3())) {
      String p3 = c.p3();
      where.append(" AND op.mapsheet_quad = :quad AND op.mapsheet_sub_quad = :subQuad");
      p.addValue("quad", p3.substring(0, 1)).addValue("subQuad", p3.substring(p3.length() - 1));
    }
    if (given(c.p4())) {
      where.append(" AND TRIM(op.opening_number) = TRIM(LPAD(:openingNumber, 4))");
      p.addValue("openingNumber", c.p4());
    }
    if (given(c.openingId())) {
      where.append(" AND atu.opening_id = :openingId");
      p.addValue("openingId", c.openingId());
    }
    if (given(c.licenseeOpeningId())) {
      where.append(" AND op.licensee_opening_id LIKE :licenseeOpeningId");
      p.addValue("licenseeOpeningId", "%" + c.licenseeOpeningId() + "%");
    }
    if (given(c.licenseNo())) {
      where.append(" AND cboa.forest_file_id LIKE :licenseNo");
      p.addValue("licenseNo", "%" + c.licenseNo() + "%");
    }
    if (given(c.cuttingPermit())) {
      where.append(" AND cboa.cutting_permit_id = :cp");
      p.addValue("cp", c.cuttingPermit());
    }
    if (given(c.timberMark())) {
      where.append(" AND cboa.timber_mark LIKE :timberMark");
      p.addValue("timberMark", c.timberMark() + "%");
    }
    if (given(c.cutBlockId())) {
      where.append(" AND cboa.cut_block_id = :cutBlockId");
      p.addValue("cutBlockId", c.cutBlockId());
    }
    if (given(c.actFundSrceCode())) {
      where.append(" AND atu.silv_fund_srce_code = :fundSource");
      p.addValue("fundSource", c.actFundSrceCode());
    }
    if (given(c.fiaProjectId())) {
      where.append(" AND atu.fia_project_id = :fiaProjectId");
      p.addValue("fiaProjectId", c.fiaProjectId());
    }
    // Project ID (e.g. PL2006DAR0004): SUBSTR(1,2), (3,4) unquoted, (7,3), (10).
    if (given(c.projectId())) {
      String id = c.projectId();
      where.append(" AND p.silv_base_code = :projBase AND p.fiscal_year = :projYear"
          + " AND po.org_unit_code = :projOrg AND p.project_sequence = :projSeq");
      p.addValue("projBase", substr(id, 1, 2)).addValue("projYear", c.projectFiscalYear())
          .addValue("projOrg", substr(id, 7, 3)).addValue("projSeq", substr(id, 10, Integer.MAX_VALUE));
    }
    // Select mode (arrived from RESULTS525): hide ATUs already in this project or in active/complete projects.
    if (c.silvicultureProjectId() != null) {
      where.append(" AND (atu.silviculture_project_id != :silvProjectId OR atu.silviculture_project_id IS NULL)"
          + " AND (p.silv_project_status_code NOT IN ('ACT','COM') OR p.silviculture_project_id IS NULL)");
      p.addValue("silvProjectId", c.silvicultureProjectId());
    }

    // Built here, before the client and category filters: the union ignores both (legacy).
    String union = c.includeViewable()
        ? " UNION " + select + from + where
            + " AND EXISTS (SELECT 1 FROM the.open_viewable_category ovc"
            + " WHERE ovc.open_category_code = op.open_category_code"
            + " AND ((op.opening_status_code = ovc.opening_status_code AND ovc.viewable_ind = 'Y')"
            + " OR (ovc.opening_status_code IS NULL AND ovc.viewable_ind = 'Y')))"
        : "";

    if (given(c.clientNumber()) || given(c.clientLocnCode())) {
      if (given(c.clientNumber())) {
        where.append(" AND cbcr.client_number(+) = :client AND cbco.client_number(+) = :client"
            + " AND ffca.client_number(+) = :client"
            + " AND COALESCE(cbcr.client_number, cbco.client_number, ffca.client_number) = :client");
        p.addValue("client", c.clientNumber());
      }
      if (given(c.clientLocnCode())) {
        where.append(" AND cbcr.client_locn_code(+) = :locn AND cbco.client_locn_code(+) = :locn"
            + " AND ffca.client_locn_code(+) = :locn"
            + " AND COALESCE(cbcr.client_locn_code, cbco.client_locn_code, ffca.client_locn_code) = :locn");
        p.addValue("locn", c.clientLocnCode());
      }
    }
    if (given(c.openCategoryCode())) {
      where.append(" AND op.open_category_code = :category");
      p.addValue("category", c.openCategoryCode());
    }

    return new Query(select + from + where + union, p);
  }

  /** Oracle SUBSTR(s, start, len) with a 1-based start; "" (NULL) when out of range. */
  static String substr(String s, int start, int len) {
    if (s.length() < start) return null;
    int end = (int) Math.min((long) start - 1 + len, s.length());
    return s.substring(start - 1, end);
  }

  private static boolean given(String s) {
    return s != null && !s.isEmpty();
  }

  private static Long longOrNull(ResultSet rs, String col) throws SQLException {
    long v = rs.getLong(col);
    return rs.wasNull() ? null : v;
  }
}
