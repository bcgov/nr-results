package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table SQL of {@code RESULTS_301_OPENING_INQUIRY} (package body
 * {@code V9.00797}): the GET reads and the CHANGE / CHANGE_STATUS writes.
 * Expressions that legacy formatted in SQL (dates, {@code LPAD}, implicit
 * {@code TO_CHAR} of numbers) are formatted by Oracle here too, so the texts
 * are byte-identical.
 */
@Repository
public class OpeningInquiryDao {

  private final NamedParameterJdbcTemplate jdbc;

  public OpeningInquiryDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static MapSqlParameterSource id(long openingId) {
    return new MapSqlParameterSource("id", openingId);
  }

  // ---------------------------------------------------------------- GET

  /** The TSB outputs of GET (lines 266-300). */
  public record Tsb(String number, String descriptionDisplay, String displayOnly) {}

  /**
   * GET lines 266-300: {@code c_pfu} (first PFU of the prime licence); type V shows the
   * management unit id; another management unit shows {@code code - description};
   * no management unit shows the opening's own TSB, editable ({@code displayOnly = 'N'}).
   */
  public Tsb tsb(long openingId) {
    List<String[]> pfu = jdbc.query("SELECT pfu.mgmt_unit_id, pfu.mgmt_unit_type"
            + " FROM the.opening o, the.cut_block_open_admin cboa, the.prov_forest_use pfu"
            + " WHERE o.opening_id = :id AND o.opening_id = cboa.opening_id"
            + " AND cboa.opening_prime_licence_ind = 'Y' AND cboa.forest_file_id = pfu.forest_file_id(+)",
        id(openingId), (rs, i) -> new String[] {rs.getString(1), rs.getString(2)});
    String mgmtUnitId = pfu.isEmpty() ? null : pfu.get(0)[0];
    String mgmtUnitType = pfu.isEmpty() ? null : pfu.get(0)[1];
    if ("V".equals(mgmtUnitType)) return new Tsb(mgmtUnitId, mgmtUnitId, "Y");
    if (mgmtUnitId != null) {
      List<String> d = jdbc.queryForList("SELECT tsb_number_code || ' - ' || description FROM the.tsb_number_code"
          + " WHERE tsb_number_code = :mu", new MapSqlParameterSource("mu", mgmtUnitId), String.class);
      return new Tsb(mgmtUnitId, d.isEmpty() ? null : d.get(0), "Y");
    }
    List<String> t = jdbc.queryForList("SELECT tsb_number_code FROM the.opening WHERE opening_id = :id",
        id(openingId), String.class);
    return new Tsb(t.isEmpty() ? null : t.get(0), null, "N");
  }

  /** The main {@code SELECT DISTINCT ... INTO} of GET (lines 306-423), columns as legacy formatted them. */
  public record Header(
      String openingNumber1, String openingNumber2, String openingNumber3, String openingNumber4,
      String licenseeOpeningId, String spExemptInd, String openCategoryCode, String tenureAdminOrgNo,
      String tenureAdminOrgDesc, String openCategoryDesc, String tenureTypeCode, String tenureTypeDesc,
      String blockStatusSt, String blockStatusDesc, String adminDistrictNo, String adminDistrictDesc,
      String mgmtUnitTypeCode, String mgmtUnitTypeDesc, String mgmtUnitId, String mgmtUnitIdDesc,
      String actHarvStartDt, String prevStandTypeCode, String prevTreeSpp1Code, String prevTreeSpp2Code,
      String ageClassCode, String prevHeightClassCode, String prevStockingClassCode, String prevSiteIndex,
      String prevSiteIndexSourceCode, String maxAllowPermntAccessPct, String openingGrossArea, String updateUserid,
      String updateTimestamp, Long revisionCount, String distAdminZone, String openingLocnName,
      String originalApproval) {}

  static final String HEADER_SQL = "SELECT DISTINCT"
      + " LPAD(o.mapsheet_grid, 3) || o.mapsheet_letter AS opening_number_1"
      + ", LPAD(o.mapsheet_square, 3, 0) AS opening_number_2"
      + ", DECODE(o.mapsheet_quad, NULL, NULL, o.mapsheet_quad || '.' || o.mapsheet_sub_quad) AS opening_number_3"
      + ", o.opening_number AS opening_number_4"
      + ", o.licensee_opening_id, cb.sp_exempt_ind, o.open_category_code"
      + ", TO_CHAR(NVL(ha_district.forest_district, pmc_district.forest_district)) AS tenure_admin_org_no"
      + ", NVL(DECODE(ha_district.org_unit_code || ' - ' || ha_district.org_unit_name, ' - ', NULL,"
      + "        ha_district.org_unit_code || ' - ' || ha_district.org_unit_name),"
      + "      DECODE(pmc_district.org_unit_code || ' - ' || pmc_district.org_unit_name, ' - ', NULL,"
      + "        pmc_district.org_unit_code || ' - ' || pmc_district.org_unit_name)) AS tenure_admin_org_desc"
      + ", occ.description AS open_category_desc"
      + ", pfu.file_type_code AS tenure_type_code, ftc.description AS tenure_type_desc"
      + ", cb.block_status_st, bsc.description AS block_status_desc"
      + ", TO_CHAR(o.admin_district_no) AS admin_district_no"
      + ", DECODE(ou.org_unit_code || ' - ' || ou.org_unit_name, ' - ', NULL,"
      + "     ou.org_unit_code || ' - ' || ou.org_unit_name) AS admin_district_desc"
      + ", pfu.mgmt_unit_type AS mgmt_unit_type_code, mutc.description AS mgmt_unit_type_desc"
      + ", pfu.mgmt_unit_id, fmu.description AS mgmt_unit_id_desc"
      + ", TO_CHAR(cboa.disturbance_start_date, 'YYYY-MM-DD') AS act_harv_start_dt"
      + ", o.prev_stocking_status_code, o.prev_tree_spp1_code, o.prev_tree_spp2_code, o.prev_age_class_code"
      + ", o.prev_height_class_code, o.prev_stocking_class_code, TO_CHAR(o.prev_site_index) AS prev_site_index"
      + ", o.prev_site_index_source_code, TO_CHAR(o.max_allow_permnt_access_pct) AS max_allow_permnt_access_pct"
      + ", TO_CHAR(cboa.opening_gross_area) AS opening_gross_area"
      + ", o.update_userid, TO_CHAR(o.update_timestamp, 'YYYY-MM-DD HH:MI:SS AM') AS update_timestamp"
      + ", o.revision_count, o.dist_admin_zone, o.opening_locn_name"
      + ", DECODE(o.approve_date, TO_DATE('9999-12-31', 'YYYY-MM-DD'), NULL,"
      + "     o.app_ent_by_userid || ' ' || TO_CHAR(o.approve_date, 'YYYY-MM-DD')) AS original_approval"
      + " FROM the.cut_block cb, the.opening o, the.prov_forest_use pfu, the.mgmt_unit_type_code mutc,"
      + "      the.forest_mgmt_unit fmu, the.cut_block_open_admin cboa, the.open_category_code occ,"
      + "      the.block_status_code bsc, the.org_unit ou, the.file_type_code ftc,"
      + "      (SELECT xref.hva_skey hva_skey, ha.forest_district, tou.org_unit_code, tou.org_unit_name"
      + "         FROM the.harvesting_hauling_xref xref, the.harvesting_authority ha, the.org_unit tou"
      + "        WHERE xref.hva_skey = ha.hva_skey AND ha.forest_district = tou.org_unit_no(+)) ha_district,"
      + "      (SELECT pmc.timber_mark, pmc.forest_district, tou.org_unit_code, tou.org_unit_name"
      + "         FROM the.private_mark_certificate pmc, the.org_unit tou"
      + "        WHERE pmc.forest_district = tou.org_unit_no(+)) pmc_district"
      + " WHERE o.opening_id = :id"
      + "   AND o.opening_id = cboa.opening_id"
      + "   AND cboa.opening_prime_licence_ind = 'Y'"
      + "   AND cboa.forest_file_id = pfu.forest_file_id(+)"
      + "   AND cboa.cb_skey = cb.cb_skey(+)"
      + "   AND o.admin_district_no = ou.org_unit_no(+)"
      + "   AND pfu.mgmt_unit_type = mutc.mgmt_unit_type_code(+)"
      + "   AND pfu.mgmt_unit_id = fmu.mgmt_unit_id(+)"
      + "   AND pfu.mgmt_unit_type = fmu.mgmt_unit_type_code(+)"
      + "   AND pfu.file_type_code = ftc.file_type_code(+)"
      + "   AND o.open_category_code = occ.open_category_code(+)"
      + "   AND cb.block_status_st = bsc.block_status_code(+)"
      + "   AND cb.hva_skey = ha_district.hva_skey(+)"
      + "   AND cboa.timber_mark = pmc_district.timber_mark(+)";

  /**
   * The header row. Legacy's {@code SELECT ... INTO} had no handler, so an opening
   * without exactly one distinct prime row raised a system error: the same happens
   * here ({@code IncorrectResultSizeDataAccessException}, a 500).
   */
  public Header header(long openingId) {
    List<Header> rows = jdbc.query(HEADER_SQL, id(openingId), OpeningInquiryDao::mapHeader);
    return DataAccessUtils.requiredSingleResult(rows);
  }

  private static Header mapHeader(ResultSet rs, int i) throws SQLException {
    Object rc = rs.getObject("REVISION_COUNT");
    return new Header(rs.getString("OPENING_NUMBER_1"), rs.getString("OPENING_NUMBER_2"),
        rs.getString("OPENING_NUMBER_3"), rs.getString("OPENING_NUMBER_4"), rs.getString("LICENSEE_OPENING_ID"),
        rs.getString("SP_EXEMPT_IND"), rs.getString("OPEN_CATEGORY_CODE"), rs.getString("TENURE_ADMIN_ORG_NO"),
        rs.getString("TENURE_ADMIN_ORG_DESC"), rs.getString("OPEN_CATEGORY_DESC"), rs.getString("TENURE_TYPE_CODE"),
        rs.getString("TENURE_TYPE_DESC"), rs.getString("BLOCK_STATUS_ST"), rs.getString("BLOCK_STATUS_DESC"),
        rs.getString("ADMIN_DISTRICT_NO"), rs.getString("ADMIN_DISTRICT_DESC"), rs.getString("MGMT_UNIT_TYPE_CODE"),
        rs.getString("MGMT_UNIT_TYPE_DESC"), rs.getString("MGMT_UNIT_ID"), rs.getString("MGMT_UNIT_ID_DESC"),
        rs.getString("ACT_HARV_START_DT"), rs.getString("PREV_STOCKING_STATUS_CODE"),
        rs.getString("PREV_TREE_SPP1_CODE"), rs.getString("PREV_TREE_SPP2_CODE"), rs.getString("PREV_AGE_CLASS_CODE"),
        rs.getString("PREV_HEIGHT_CLASS_CODE"), rs.getString("PREV_STOCKING_CLASS_CODE"),
        rs.getString("PREV_SITE_INDEX"), rs.getString("PREV_SITE_INDEX_SOURCE_CODE"),
        rs.getString("MAX_ALLOW_PERMNT_ACCESS_PCT"), rs.getString("OPENING_GROSS_AREA"),
        rs.getString("UPDATE_USERID"), rs.getString("UPDATE_TIMESTAMP"),
        rc == null ? null : ((Number) rc).longValue(),
        rs.getString("DIST_ADMIN_ZONE"), rs.getString("OPENING_LOCN_NAME"), rs.getString("ORIGINAL_APPROVAL"));
  }

  /** GET lines 427-461: 'Yes' when an undeclared milestone of the type is past its late due date. */
  public String overdueInd(long openingId, String milestoneType) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM dual WHERE EXISTS (SELECT * FROM the.stocking_standard_unit su,"
            + " the.stocking_milestone sm WHERE su.opening_id = :id"
            + " AND su.stocking_standard_unit_id = sm.stocking_standard_unit_id"
            + " AND sm.silv_milestone_type_code = :type AND sm.due_late_date < SYSDATE AND sm.declared_date IS NULL)",
        id(openingId).addValue("type", milestoneType), Integer.class);
    return n != null && n > 0 ? "Yes" : "No";
  }

  /** GET line 465: 'Yes' when the opening has any OPENING_COMMENT_LINK. */
  public String commentInd(long openingId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.opening_comment_link WHERE opening_id = :id",
        id(openingId), Integer.class);
    return n != null && n > 0 ? "Yes" : "No";
  }

  /** {@code convert_to_char(RESULTS_GET_SP_SPATIAL_DATE(id))}: latest rendered SP map image, or null. */
  public String spSpatialDate(long openingId) {
    List<String> d = jdbc.queryForList("SELECT TO_CHAR(update_timestamp, 'YYYY-MM-DD') FROM the.opening_map_image"
            + " WHERE opening_id = :id AND silv_map_category_code = 'SP' AND xml_render_complete_ind = 'Y'"
            + " ORDER BY update_timestamp DESC",
        id(openingId), String.class);
    return d.isEmpty() ? null : d.get(0);
  }

  /**
   * {@code RESULTS_IS_BC_TIMBER_SALES(id)} (FUNCTIONS V10.01489): the BCTS org unit code
   * when the opening is FTSBF and the licence is BCTS (SB-funded PFU, or an A-licensee /
   * O-R block client whose default district is a TSO); the first code found in the
   * order c2, c3, c4; otherwise NULL.
   */
  public String bcTimberSales(long openingId) {
    Integer c1 = jdbc.queryForObject("SELECT COUNT(*) FROM the.opening o WHERE o.open_category_code = 'FTSBF'"
        + " AND o.opening_id = :id", id(openingId), Integer.class);
    List<String> c2 = jdbc.queryForList("SELECT ou.org_unit_code FROM the.cut_block_open_admin cboa"
        + " INNER JOIN the.prov_forest_use pfu ON cboa.forest_file_id = pfu.forest_file_id"
        + " INNER JOIN the.org_unit ou ON pfu.bcts_org_unit = ou.org_unit_no"
        + " WHERE cboa.opening_id = :id AND pfu.sb_funded_ind = 'Y'", id(openingId), String.class);
    List<String> c3 = jdbc.queryForList("SELECT ou.org_unit_code FROM the.cut_block_open_admin cboa"
        + " INNER JOIN the.prov_forest_use pfu ON cboa.forest_file_id = pfu.forest_file_id"
        + " INNER JOIN the.forest_file_client ffc ON pfu.forest_file_id = ffc.forest_file_id"
        + " INNER JOIN the.dist_tenr_deflt dtd ON dtd.client_number = ffc.client_number"
        + " INNER JOIN the.org_unit ou ON dtd.admin_forest_dist = ou.org_unit_no"
        + " WHERE ffc.forest_file_client_type_code = 'A' AND ou.org_level_code = 'T' AND cboa.opening_id = :id",
        id(openingId), String.class);
    List<String> c4 = jdbc.queryForList("SELECT ou.org_unit_code FROM the.cut_block_open_admin cboa"
        + " INNER JOIN the.cut_block cb ON cb.cb_skey = cboa.cb_skey"
        + " INNER JOIN the.cut_block_client cbc ON cb.cb_skey = cbc.cb_skey"
        + " INNER JOIN the.dist_tenr_deflt dtd ON dtd.client_number = cbc.client_number"
        + " INNER JOIN the.org_unit ou ON dtd.admin_forest_dist = ou.org_unit_no"
        + " WHERE (cbc.cut_block_client_type_code = 'O' OR cbc.cut_block_client_type_code = 'R')"
        + " AND ou.org_level_code = 'T' AND cboa.opening_id = :id", id(openingId), String.class);
    return bcTimberSales(c1 != null && c1 > 0, c2, c3, c4);
  }

  /** The function's decision on its four cursors ({@code orgunitcode := ''} is NULL, so the first row found wins). */
  static String bcTimberSales(boolean inResults, List<String> c2, List<String> c3, List<String> c4) {
    String code = null;
    for (List<String> c : List.of(c2, c3, c4)) {
      for (String s : c) {
        if (code == null) code = s;
      }
    }
    boolean inFta = !c2.isEmpty() || !c3.isEmpty() || !c4.isEmpty();
    return inResults && inFta ? code : null;
  }

  /** {@code c_current_amendment}: latest amendment's {@code amendment_userid || ' ' || date}, or null. */
  public String currentAmendment(long openingId) {
    List<String> a = jdbc.queryForList("SELECT amendment_userid || ' ' || TO_CHAR(amendment_date, 'YYYY-MM-DD')"
            + " FROM the.opening_amendment_history WHERE opening_id = :id ORDER BY opening_amendment_number DESC",
        id(openingId), String.class);
    return a.isEmpty() ? null : a.get(0);
  }

  /** One group of {@code get_milestone_information.c_milestone}. */
  public record MilestoneGroup(String type, long declaredCount, long milestoneCount, String declaredDate,
      String dueLateMonth, String lateOffsetYears, String extentFeasibleDeclaredInd) {}

  public List<MilestoneGroup> milestoneGroups(long openingId) {
    return jdbc.query("SELECT sm.silv_milestone_type_code, COUNT(sm.declared_date) declared_count,"
            + " COUNT(1) milestone_count, TO_CHAR(MAX(sm.declared_date), 'YYYY-MM-DD') declared_date,"
            + " TO_CHAR(MAX(sm.due_late_date), 'YYYY-MM') due_late_month,"
            + " TO_CHAR(MAX(sm.late_offset_years)) late_offset_years,"
            + " MAX(sm.extent_feasible_declared_ind) extent_feasible_declared_ind"
            + " FROM the.stocking_standard_unit ssu, the.stocking_milestone sm"
            + " WHERE ssu.opening_id = :id AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id"
            + " AND sm.silv_milestone_type_code IN ('FG', 'PH', 'RG')"
            + " GROUP BY sm.silv_milestone_type_code",
        id(openingId), (rs, i) -> new MilestoneGroup(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4),
            rs.getString(5), rs.getString(6), rs.getString(7)));
  }

  /**
   * Cursor {@code P_RESULTS}: OVL map images in entry order. Maps are now drawn live (migration plan Q12) and no new
   * images are rendered, so an opening with geometry but no OVL image gets one row for the current overlay, dated
   * by its OPENING_GEOMETRY update (the 342 link ignores the image id and always shows the current overlay).
   */
  public List<OpeningInquiry.MapImage> maps(long openingId) {
    List<OpeningInquiry.MapImage> rows = jdbc.query("SELECT TO_CHAR(omi.opening_map_image_id) opening_map_image_id,"
            + " TO_CHAR(omi.entry_timestamp, 'YYYY-MM-DD') opening_map_date, omi.xml_render_complete_ind ovl_ind"
            + " FROM the.opening_map_image omi WHERE omi.opening_id = :id AND omi.silv_map_category_code = 'OVL'"
            + " ORDER BY omi.entry_timestamp",
        id(openingId), (rs, i) -> new OpeningInquiry.MapImage(rs.getString(1), rs.getString(2), rs.getString(3)));
    if (!rows.isEmpty()) {
      return rows;
    }
    return jdbc.query("SELECT TO_CHAR(og.update_timestamp, 'YYYY-MM-DD') FROM the.opening_geometry og"
            + " WHERE og.opening_id = :id",
        id(openingId), (rs, i) -> new OpeningInquiry.MapImage(null, rs.getString(1), "Y"));
  }

  /** GET lines 531-536: 'Y' when any SILV_RELIEF_APPLICATION hangs off an ATU of the opening. */
  public String frpaAppInd(long openingId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(sra.silv_relief_application_no) FROM the.silv_relief_application sra"
            + " WHERE sra.activity_treatment_unit_id IN (SELECT activity_treatment_unit_id"
            + " FROM the.activity_treatment_unit WHERE opening_id = :id)",
        id(openingId), Integer.class);
    return n != null && n > 0 ? "Y" : "N";
  }

  // ---------------------------------------------------------------- CHANGE rules

  /** CHANGE {@code c_tenure}: the opening has a blank (no tenure) CBOA row. */
  public boolean hasBlankCboaRow(long openingId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.cut_block_open_admin WHERE opening_id = :id"
        + " AND cut_block_id IS NULL AND cutting_permit_id IS NULL AND forest_file_id IS NULL"
        + " AND timber_mark IS NULL", id(openingId), Integer.class);
    return n != null && n > 0;
  }

  /** CHANGE {@code c_cat_code}: the category is in OPEN_CATEGORY_SITE_PLAN_CODE (no date filter). */
  public boolean isSitePlanCategory(String category) {
    if (category == null) return false;
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.open_category_site_plan_code"
        + " WHERE open_category_site_plan_code = :cat", new MapSqlParameterSource("cat", category), Integer.class);
    return n != null && n > 0;
  }

  /** CHANGE {@code c_area_sum}: SUM(ssu.net_area), NULL with no SU. */
  public BigDecimal sumSsuNetArea(long openingId) {
    return jdbc.queryForObject("SELECT SUM(ssu.net_area) FROM the.stocking_standard_unit ssu WHERE ssu.opening_id = :id",
        id(openingId), BigDecimal.class);
  }

  /**
   * The tombstone's {@code P_EXHIBIT_A_AREA} as CHANGE received it:
   * {@code TO_CHAR(RESULTS_GET_EXHIBIT_A_AREA(id),'fm9999990.0999')} read back with
   * {@code TO_NUMBER}, i.e. SUM(planned_gross_block_area) rounded half-up to 4 decimals.
   */
  public BigDecimal exhibitAArea(long openingId) {
    BigDecimal sum = jdbc.queryForObject("SELECT SUM(planned_gross_block_area) FROM the.cut_block_open_admin"
        + " WHERE opening_id = :id", id(openingId), BigDecimal.class);
    return sum == null ? null : sum.setScale(4, RoundingMode.HALF_UP);
  }

  /** {@code RESULTS_OPENING.GET_NAR_AREA}: NVL(SUM(ssu.net_area), 0) (the tombstone's NAR area). */
  public BigDecimal narArea(long openingId) {
    return jdbc.queryForObject("SELECT NVL(SUM(net_area), 0) FROM the.stocking_standard_unit WHERE opening_id = :id",
        id(openingId), BigDecimal.class);
  }

  /** {@code RESULTS_OPENING.GET_OPENING_ID_FROM_MAPSHEET}: first opening with the six mapsheet values, or null. */
  public Long openingIdFromMapsheet(OpeningMapsheet.Parsed p) {
    List<Long> ids = jdbc.queryForList("SELECT opening_id FROM the.opening WHERE mapsheet_grid = :grid"
            + " AND mapsheet_letter = :letter AND mapsheet_square = :square AND mapsheet_quad = :quad"
            + " AND mapsheet_sub_quad = :subQuad AND opening_number = :num",
        new MapSqlParameterSource("grid", p.grid()).addValue("letter", p.letter()).addValue("square", p.square())
            .addValue("quad", p.quad()).addValue("subQuad", p.subQuad()).addValue("num", p.number()),
        Long.class);
    return ids.isEmpty() ? null : ids.get(0);
  }

  /** OPENING.ADMIN_DISTRICT_NO (the tombstone's org unit), or null when the opening is gone. */
  public Long adminDistrictNo(long openingId) {
    List<Long> v = jdbc.queryForList("SELECT admin_district_no FROM the.opening WHERE opening_id = :id",
        id(openingId), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  // ---------------------------------------------------------------- CHANGE writes

  /** The posted header values CHANGE writes to OPENING. */
  public record HeaderUpdate(String tsbNumber, boolean tsbEditable, OpeningMapsheet.Parsed mapsheet,
      String licenseeOpeningId, String openCategoryCode, String openingStatusCode, String prevStandTypeCode,
      String prevTreeSpp1Code, String prevTreeSpp2Code, String ageClassCode, String prevHeightClassCode,
      String prevStockingClassCode, BigDecimal prevSiteIndex, String prevSiteIndexSourceCode,
      BigDecimal maxAllowPermntAccessPct, String distAdminZone) {}

  /**
   * CHANGE lines 695-724: {@code UPDATE opening ... WHERE opening_id AND revision_count};
   * 0 rows is {@code record.modified:results_301_opening_inquiry,CHANGE,OPENING}.
   * {@code opening_locn_name} is not updated (as legacy).
   */
  public void updateHeader(long openingId, long revisionCount, HeaderUpdate u, UserContext user) {
    LockedWrite w = LockedWrite.update("the.opening");
    if (u.tsbEditable()) w.set("tsb_number_code", u.tsbNumber()); // DECODE(p_tsb_display_only,'N',p_tsb_number,tsb_number_code)
    w.set("mapsheet_grid", u.mapsheet().grid())
        .set("mapsheet_letter", u.mapsheet().letter())
        .set("mapsheet_square", u.mapsheet().square())
        .set("mapsheet_quad", u.mapsheet().quad())
        .set("mapsheet_sub_quad", u.mapsheet().subQuad())
        .set("opening_number", u.mapsheet().number())
        .set("licensee_opening_id", u.licenseeOpeningId())
        .set("open_category_code", u.openCategoryCode())
        .set("opening_status_code", u.openingStatusCode())
        .set("prev_stocking_status_code", u.prevStandTypeCode())
        .set("prev_tree_spp1_code", u.prevTreeSpp1Code())
        .set("prev_tree_spp2_code", u.prevTreeSpp2Code())
        .set("prev_age_class_code", u.ageClassCode())
        .set("prev_height_class_code", u.prevHeightClassCode())
        .set("prev_stocking_class_code", u.prevStockingClassCode())
        .set("prev_site_index", u.prevSiteIndex())
        .set("prev_site_index_source_code", u.prevSiteIndexSourceCode())
        .set("max_allow_permnt_access_pct", u.maxAllowPermntAccessPct())
        .set("dist_admin_zone", u.distAdminZone())
        .where("opening_id", openingId)
        .revision(revisionCount)
        .by(user)
        .onConflict(RevisionCheck.modified("results_301_opening_inquiry", "CHANGE", "OPENING"))
        .execute(jdbc);
  }

  /** All CBOA rows of the opening, locked, as the audit "before" images (upper-case columns). */
  public List<Map<String, Object>> lockCboaRows(long openingId) {
    return jdbc.queryForList("SELECT * FROM the.cut_block_open_admin WHERE opening_id = :id"
        + " ORDER BY cut_block_open_admin_id FOR UPDATE", id(openingId));
  }

  /** A CBOA row by id (the audit "after" image), or null. */
  public Map<String, Object> cboaRow(Object cboaId) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM the.cut_block_open_admin"
        + " WHERE cut_block_open_admin_id = :pk", new MapSqlParameterSource("pk", cboaId));
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * CHANGE line 739: the gross area on <em>every</em> CBOA row of the opening, with no
   * audit-column or revision change (as legacy).
   */
  public void setCboaGrossArea(long openingId, BigDecimal gross) {
    jdbc.update("UPDATE the.cut_block_open_admin SET opening_gross_area = :gross WHERE opening_id = :id",
        id(openingId).addValue("gross", gross));
  }

  /**
   * CHANGE lines 747-756: FTA {@code CUT_BLOCK.SP_EXEMPT_IND} of the prime licence's block.
   * Returns the row count (more than 1 is an error in the caller).
   */
  public int updateCutBlockSpExempt(long openingId, String spExemptInd, UserContext user) {
    return jdbc.update("UPDATE the.cut_block SET sp_exempt_ind = :ind, update_userid = :user,"
            + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE cb_skey IN (SELECT cb_skey FROM the.cut_block_open_admin WHERE opening_id = :id"
            + " AND opening_prime_licence_ind = 'Y')",
        id(openingId).addValue("ind", spExemptInd).addValue("user", user.userId()));
  }

  /** CHANGE_STATUS: {@code MAX(results_audit_event_id)} of the opening (legacy {@code P_AUDIT_EVENT_ID}). */
  public Long maxAuditEventId(long openingId) {
    return jdbc.queryForObject("SELECT MAX(results_audit_event_id) FROM the.results_audit_event WHERE opening_id = :id",
        id(openingId), Long.class);
  }

  /**
   * CHANGE_STATUS lines 1205-1215: the status (RET) with the revision check; 0 rows is
   * {@code record.modified:results_301_opening_inquiry,MAINLINE,OPENING}.
   */
  public void updateStatus(long openingId, long revisionCount, String status, UserContext user) {
    LockedWrite.update("the.opening")
        .set("opening_status_code", status)
        .where("opening_id", openingId)
        .revision(revisionCount)
        .by(user)
        .onConflict(RevisionCheck.modified("results_301_opening_inquiry", "MAINLINE", "OPENING"))
        .execute(jdbc);
  }
}
