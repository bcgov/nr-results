package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.opening.stocking.common.FspIdList;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * STOCKING_STANDARD_UNIT, STOCKING_ECOLOGY, the opening and regime reads, and the rationale comment for
 * RESULTS311: {@code RESULTS_311_APP_VAR} GET / SAVE_SU / REMOVE / save_comment (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00802__RESULTS_311_APP_VAR.sql}), the entity packages
 * {@code RESULTS_STOCKING_STANDARD_UNIT} (V9.00894) and {@code RESULTS_STOCKING_ECOLOGY} (V9.00882),
 * {@code RESULTS_UPSERT_RATIONALE_CMT} (V7.02431) with {@code RESULTS_SILVICULTURE_COMMENT} (V9.00877), and the
 * standalone functions RESULTS_IS_ELECTION197, RESULTS_GET_FSP_ID_LIST, RESULTS_ISFREEGROWINGDECLARED,
 * RESULTS_MILESTONES_DECLARED, RESULTS_IS_SPATIAL_REQUIRED. SSU and SE changes are audited
 * ({@code RESULTS_SSU_AR_IUD_TRG}, {@code RESULTS_SE_AR_IUD_TRG}) under the event in force, the SU geometry delete
 * by {@code RESULTS_SSG_AR_IUD_TRG} ({@link GeoAudit}).
 */
@Repository
public class Su311Dao {

  /** {@code RESULTS_CONSTANTS.C_DEFAULT_MAX_SOIL_DISTURB}. */
  static final BigDecimal DEFAULT_MAX_SOIL = BigDecimal.valueOf(5);

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final GeoAudit geoAudit;

  public Su311Dao(NamedParameterJdbcTemplate jdbc, AuditService audit, GeoAudit geoAudit) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.geoAudit = geoAudit;
  }

  /** {@code RESULTS_STOCKING_STANDARD_GEOM.init(ssu)}: the geometry row's revision. */
  static final String GEOMETRY_REVISION = "SELECT revision_count FROM the.stocking_standard_geometry"
      + " WHERE stocking_standard_unit_id = :ssu";
  /** {@code RESULTS_STOCKING_STANDARD_GEOM.remove}: at the revision {@code init} read. */
  static final String DELETE_GEOMETRY = "DELETE FROM the.stocking_standard_geometry"
      + " WHERE stocking_standard_unit_id = :ssu AND revision_count = :rc";

  /** OPENING values the screen and the rules use. */
  public record OpeningInfo(String statusCode, Long revisionCount, String approveDate, String openCategoryCode,
      Long adminDistrictNo, BigDecimal grossArea, String spExemptInd, boolean spatialRequired) {}

  /**
   * GET's opening read plus {@code edit_standard}'s {@code opening_cur} (admin district, gross area and SP-exempt
   * indicator of the prime licence's CBOA / cut block) and {@code RESULTS_IS_SPATIAL_REQUIRED(opening, category,
   * approve date, SYSDATE)}, evaluated by Oracle (its NULL logic is the rule). Null when the opening is gone.
   */
  public OpeningInfo opening(long openingId) {
    List<OpeningInfo> r = jdbc.query("SELECT o.opening_status_code, o.revision_count,"
            + " TO_CHAR(o.approve_date, 'YYYY-MM-DD') approve_date, o.open_category_code, o.admin_district_no,"
            + " (SELECT c.opening_gross_area FROM the.cut_block_open_admin c WHERE c.opening_id = o.opening_id"
            + "   AND c.opening_prime_licence_ind = 'Y' AND ROWNUM = 1) gross_area,"
            + " (SELECT cb.sp_exempt_ind FROM the.cut_block_open_admin c, the.cut_block cb"
            + "   WHERE c.opening_id = o.opening_id AND c.opening_prime_licence_ind = 'Y' AND cb.cb_skey = c.cb_skey"
            + "   AND ROWNUM = 1) sp_exempt_ind,"
            + " CASE WHEN SYSDATE > (SELECT osr.spatial_required_date FROM the.opening_spatial_requirement osr"
            + "     WHERE osr.open_category_code = o.open_category_code"
            + "       AND NVL(osr.business_area_description, ' ') = 'OPENING' AND ROWNUM = 1)"
            + "   AND NOT (o.approve_date < DATE '2003-12-01'"
            + "     AND NVL((SELECT MAX(omi.update_timestamp) FROM the.opening_map_image omi"
            + "       WHERE omi.opening_id = o.opening_id AND omi.silv_map_category_code = 'SP'"
            + "         AND omi.xml_render_complete_ind = 'Y'), DATE '0001-01-01') < DATE '2005-05-01')"
            + " THEN 'Y' ELSE 'N' END spatial_required"
            + " FROM the.opening o WHERE o.opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new OpeningInfo(rs.getString(1), longOrNull(rs.getObject(2)), nz(rs.getString(3)), rs.getString(4),
            longOrNull(rs.getObject(5)), rs.getBigDecimal(6), rs.getString(7), "Y".equals(rs.getString(8))));
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code sil_get_org_unit_code(no) || ' - ' || sil_get_org_desc(no)}. */
  public String orgUnitName(String orgUnitNo) {
    if (orgUnitNo == null || orgUnitNo.isBlank()) return " - ";
    List<String> r = jdbc.queryForList("SELECT org_unit_code || ' - ' || org_unit_name FROM the.org_unit"
        + " WHERE org_unit_no = :no", new MapSqlParameterSource("no", orgUnitNo.trim()), String.class);
    return r.isEmpty() ? " - " : nz(r.get(0));
  }

  /** The GET list cursor's keys, ordered by SU. */
  public List<Su311Views.UnitRow> units(long openingId) {
    return jdbc.query("SELECT stocking_standard_unit_id, standards_unit_id, standards_regime_id"
            + " FROM the.stocking_standard_unit WHERE opening_id = :id ORDER BY standards_unit_id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new Su311Views.UnitRow(rs.getLong(1), rs.getString(2), text(rs.getBigDecimal(3))));
  }

  /** One SU's stored values (GET list item and detail select, without milestones and layers). */
  public record UnitRow(long ssuId, long openingId, String standardsUnitId, BigDecimal netArea,
      BigDecimal maxAllowSoilDistPct, String varianceInd, Long standardsRegimeId, long revisionCount,
      String standardsRegimeName, String expiryDate, String standardsObjective, String geographicDescription,
      String additionalStandards, Long stockingEcologyId, Long revisionCountSe, BecFields bec, String commentYn,
      String stdsRegimeIdDisplayOnly, String regenDate) {}

  public UnitRow unit(long openingId, long ssuId) {
    List<UnitRow> r = jdbc.query("SELECT ssu.stocking_standard_unit_id, ssu.opening_id, ssu.standards_unit_id,"
            + " ssu.net_area, ssu.max_allow_soil_disturbance_pct, ssu.variance_ind, ssu.standards_regime_id,"
            + " ssu.revision_count, sr.standards_regime_name, TO_CHAR(sr.expiry_date, 'YYYY-MM-DD'),"
            + " sr.standards_objective, sr.geographic_description, sr.additional_standards,"
            + " se.stocking_ecology_id, se.revision_count, se.bgc_zone_code, se.bgc_subzone_code, se.bgc_variant,"
            + " se.bgc_phase, se.bec_site_series, se.bec_site_type, se.bec_seral,"
            + " CASE WHEN EXISTS (SELECT 1 FROM the.stocking_comment_link scl"
            + "   WHERE scl.stocking_standard_unit_id = ssu.stocking_standard_unit_id) THEN 'Y' ELSE 'N' END,"
            + " CASE WHEN EXISTS (SELECT 1 FROM the.stocking_milestone sm"
            + "   WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id AND sm.declared_date IS NOT NULL)"
            + "   THEN 'Y' ELSE 'N' END,"
            + " (SELECT TO_CHAR(sm.due_late_date, 'YYYY-MM-DD') FROM the.stocking_milestone sm"
            + "   WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
            + "     AND sm.silv_milestone_type_code = 'RG')"
            + " FROM the.stocking_standard_unit ssu"
            + " LEFT JOIN the.stocking_ecology se ON se.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
            + "   AND se.opening_id = ssu.opening_id"
            + " LEFT JOIN the.standards_regime sr ON sr.standards_regime_id = ssu.standards_regime_id"
            + " WHERE ssu.stocking_standard_unit_id = :ssu AND ssu.opening_id = :opening",
        new MapSqlParameterSource("ssu", ssuId).addValue("opening", openingId),
        (rs, i) -> new UnitRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getBigDecimal(4),
            rs.getBigDecimal(5), rs.getString(6), longOrNull(rs.getObject(7)), rs.getLong(8), rs.getString(9),
            rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13), longOrNull(rs.getObject(14)),
            longOrNull(rs.getObject(15)), new BecFields(rs.getString(16), rs.getString(17), rs.getString(18),
                rs.getString(19), rs.getString(20), rs.getString(21), rs.getString(22)),
            rs.getString(23), rs.getString(24), rs.getString(25)));
    return r.isEmpty() ? null : r.get(0);
  }

  /** The SSU's stored regime (edit_standard {@code standard_exists_cur}); empty when the SU is not found. */
  public boolean exists(long ssuId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_standard_unit WHERE stocking_standard_unit_id"
        + " = :ssu", new MapSqlParameterSource("ssu", ssuId), Integer.class);
    return n != null && n > 0;
  }

  /** {@code StandardsManager.getStandardsData}'s regime values (RESULTS_505_STDS_PROPOSAL.GET), or null. */
  public Su311Views.Regime regime(BigDecimal regimeId) {
    List<Su311Views.Regime> r = jdbc.query("SELECT standards_regime_id, standards_regime_name, regen_obligation_ind,"
            + " regen_delay_offset_yrs, free_growing_early_offset_yrs, free_growing_late_offset_yrs,"
            + " no_regen_early_offset_yrs, no_regen_late_offset_yrs, additional_standards"
            + " FROM the.standards_regime WHERE standards_regime_id = :id",
        new MapSqlParameterSource("id", regimeId),
        (rs, i) -> new Su311Views.Regime(text(rs.getBigDecimal(1)), nz(rs.getString(2)), nz(rs.getString(3)),
            text(rs.getBigDecimal(4)), text(rs.getBigDecimal(5)), text(rs.getBigDecimal(6)),
            text(rs.getBigDecimal(7)), text(rs.getBigDecimal(8)), nz(rs.getString(9))));
    return r.isEmpty() ? null : r.get(0);
  }

  /** The regime's validity facts for {@code edit_ssid} ({@code c_ssid}); null when not found. */
  public record RegimeFacts(String statusCode, boolean notCurrent, int clients) {}

  public RegimeFacts regimeFacts(BigDecimal regimeId) {
    List<RegimeFacts> r = jdbc.query("SELECT r.standards_regime_status_code,"
            + " CASE WHEN r.expiry_date < TRUNC(SYSDATE) OR r.effective_date > TRUNC(SYSDATE) THEN 'Y' ELSE 'N' END,"
            + " (SELECT COUNT(*) FROM the.standards_regime_client rc WHERE rc.standards_regime_id = r.standards_regime_id)"
            + " FROM the.standards_regime r WHERE r.standards_regime_id = :id",
        new MapSqlParameterSource("id", regimeId),
        (rs, i) -> new RegimeFacts(rs.getString(1), "Y".equals(rs.getString(2)), rs.getInt(3)));
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code c_ssid_client}: the client is listed for the regime. */
  public boolean regimeHasClient(BigDecimal regimeId, String clientNumber) {
    return count("SELECT COUNT(*) FROM the.standards_regime_client WHERE standards_regime_id = :id"
        + " AND client_number = :client", new MapSqlParameterSource("id", regimeId).addValue("client", clientNumber)) > 0;
  }

  /** {@code c_ssid_org}: the district, its region or rollup district is a regime org unit, or one is HQ. */
  public boolean regimeCoversDistrict(BigDecimal regimeId, Long adminDistrictNo) {
    if (adminDistrictNo == null) return false;
    String units = "SELECT srou.org_unit_no FROM the.standards_regime_org_unit srou WHERE srou.standards_regime_id = :id";
    return count("SELECT COUNT(*) FROM the.org_unit ou WHERE ou.org_unit_no = :district"
        + " AND (ou.rollup_region_no IN (" + units + ") OR :district IN (" + units + ")"
        + " OR ou.rollup_dist_no IN (" + units + ")"
        + " OR 'H' IN (SELECT ou2.org_level_code FROM the.standards_regime_org_unit srou, the.org_unit ou2"
        + "   WHERE srou.standards_regime_id = :id AND srou.org_unit_no = ou2.org_unit_no))",
        new MapSqlParameterSource("id", regimeId).addValue("district", adminDistrictNo)) > 0;
  }

  /** {@code RESULTS_IS_ELECTION197}: the regime is linked to an FSP with FRPA197_ELECTION_IND 'Y'. */
  public boolean isElection197(BigDecimal regimeId) {
    if (regimeId == null) return false;
    return count("SELECT COUNT(*) FROM the.forest_stewardship_plan f, the.fsp_standards_regime_xref x"
        + " WHERE f.frpa197_election_ind = 'Y' AND f.fsp_id = x.fsp_id AND x.standards_regime_id = :id",
        new MapSqlParameterSource("id", regimeId)) > 0;
  }

  /**
   * {@code RESULTS_GET_FSP_ID_LIST}: {@code ROWNUM < 5} is applied before ORDER BY, so the first four XREF rows
   * in row order, then sorted by FSP id (shared with 310/312 via {@link FspIdList}).
   */
  public List<String> fspIds(BigDecimal regimeId) {
    if (regimeId == null) return List.of();
    List<BigDecimal> all = jdbc.queryForList("SELECT fsp_id FROM the.fsp_standards_regime_xref"
            + " WHERE standards_regime_id = :id", new MapSqlParameterSource("id", regimeId), BigDecimal.class);
    return FspIdList.firstFourSorted(all, BigDecimal::longValue).stream().map(Su311Dao::text).toList();
  }

  /** {@code FSPLinks}: each FSP id with {@code RESULTS_FSP_AMD_NUM} (NULL read as "0" by getInt). */
  public List<Su311Views.FspLink> fspLinks(BigDecimal regimeId) {
    List<Su311Views.FspLink> out = new ArrayList<>();
    for (String id : fspIds(regimeId)) {
      List<BigDecimal> n = jdbc.queryForList("SELECT MAX(fsp_amendment_number) FROM the.forest_stewardship_plan"
          + " WHERE fsp_id = :id AND fsp_status_code IN ('APP','INE')", new MapSqlParameterSource("id", id),
          BigDecimal.class);
      out.add(new Su311Views.FspLink(id, n.isEmpty() || n.get(0) == null ? "0" : text(n.get(0))));
    }
    return out;
  }

  /** {@code RESULTS_ISFREEGROWINGDECLARED}: an FG milestone with declare_ind 'Y'. */
  public boolean freeGrowingDeclared(Long ssuId) {
    if (ssuId == null) return false;
    return count("SELECT COUNT(*) FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
        + " AND silv_milestone_type_code = 'FG' AND declare_ind = 'Y'", new MapSqlParameterSource("ssu", ssuId)) > 0;
  }

  /** {@code standard_unit_exist_cur}: the first SSU of the opening with this SU label, or null. */
  public Long ssuWithLabel(long openingId, String standardsUnitId) {
    List<Long> r = jdbc.queryForList("SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
            + " WHERE opening_id = :id AND standards_unit_id = :su",
        new MapSqlParameterSource("id", openingId).addValue("su", standardsUnitId), Long.class);
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code standard_amd_exist_cur}: the SU label exists in the opening's amendment. */
  public boolean amendmentHasLabel(long openingId, String standardsUnitId) {
    return count("SELECT COUNT(*) FROM the.stocking_standard_unit_amd WHERE opening_id = :id"
        + " AND standards_unit_id = :su", new MapSqlParameterSource("id", openingId).addValue("su", standardsUnitId)) > 0;
  }

  /** {@code net_area_cur}: SUM(NVL(net_area,0)) of the other SUs + this one; NULL when there are no others. */
  public BigDecimal totalNetArea(long openingId, Long ssuId, BigDecimal netArea) {
    BigDecimal others = jdbc.queryForObject("SELECT SUM(NVL(net_area, 0)) FROM the.stocking_standard_unit"
            + " WHERE opening_id = :id AND (stocking_standard_unit_id != :ssu OR :ssu IS NULL)",
        new MapSqlParameterSource("id", openingId).addValue("ssu", ssuId), BigDecimal.class);
    return others == null || netArea == null ? null : others.add(netArea);
  }

  /** {@code OPEN_CATEGORY_SITE_PLAN_CODE} lists the category. */
  public boolean sitePlanCategory(String openCategoryCode) {
    return count("SELECT COUNT(1) FROM the.open_category_site_plan_code WHERE open_category_site_plan_code = :cat",
        new MapSqlParameterSource("cat", openCategoryCode)) > 0;
  }

  /** FOREST_COVER rows of the SU ({@code REMOVE_EDITS}). */
  public boolean hasForestCover(long ssuId) {
    return count("SELECT COUNT(1) FROM the.forest_cover WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssuId)) > 0;
  }

  // ── SSU / SE writes ──────────────────────────────────────────────────

  /**
   * {@code RESULTS_STOCKING_STANDARD_UNIT.add} ({@code ssu_seq}), variance 'N', revision 1. A regime with no Max
   * Soil Disturbance gives the default 5.
   */
  public long insertSsu(long openingId, String standardsUnitId, BigDecimal regimeId, BigDecimal netArea,
      BigDecimal maxSoil, UserContext user) {
    long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.ssu_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.stocking_standard_unit (stocking_standard_unit_id, opening_id, standards_unit_id,"
            + " standards_regime_id, net_area, max_allow_soil_disturbance_pct, variance_ind, "
            + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :opening, :su, :regime, :net, :soil, 'N', "
            + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("id", id).addValue("opening", openingId).addValue("su", standardsUnitId)
            .addValue("regime", regimeId).addValue("net", netArea).addValue("soil", maxSoil(regimeId, maxSoil)));
    audit.record("STOCKING_STANDARD_UNIT", "I", null, ssuRow(id));
    return id;
  }

  /**
   * {@code RESULTS_STOCKING_STANDARD_UNIT.change} from SAVE_SU: SU, regime, net area, Max Soil Disturbance (the
   * regime default rule), variance 'Y' unless COR, revision + 1, keyed by the loaded revision. Register R7: a
   * stale revision is "record modified" (legacy never read the package error).
   */
  public void updateSsu(long ssuId, long revisionCount, String standardsUnitId, BigDecimal regimeId,
      BigDecimal netArea, BigDecimal maxSoil, boolean setVariance, UserContext user) {
    Map<String, Object> before = ssuRowForUpdate(ssuId);
    LockedWrite w = LockedWrite.update("the.stocking_standard_unit")
        .set("standards_regime_id", regimeId)
        .set("standards_unit_id", standardsUnitId)
        .set("net_area", netArea)
        .set("max_allow_soil_disturbance_pct", maxSoil(regimeId, maxSoil));
    if (setVariance) w.set("variance_ind", "Y");
    w.where("stocking_standard_unit_id", ssuId).revision(revisionCount).by(user).execute(jdbc);
    audit.record("STOCKING_STANDARD_UNIT", "U", before, ssuRow(ssuId));
  }

  /**
   * The SSU variance update after a layer or species change: {@code variance_ind = DECODE(mode,'COR',variance_ind,
   * 'Y')}, the revision bumped for layers only; update user/time untouched. 0 rows is {@code record.modified2}.
   */
  public void markVariance(long ssuId, boolean cor, boolean bumpRevision) {
    Map<String, Object> before = ssuRowForUpdate(ssuId);
    LockedWrite w = LockedWrite.update("the.stocking_standard_unit")
        .setSql("variance_ind", cor ? "variance_ind" : "'Y'");
    if (bumpRevision) w.setSql("revision_count", "revision_count + 1");
    w.where("stocking_standard_unit_id", ssuId).execute(jdbc);
    audit.record("STOCKING_STANDARD_UNIT", "U", before, ssuRow(ssuId));
  }

  /**
   * {@code RESULTS_STANDARDS.update_audit_info}: SSU update user/time and revision + 1 at the loaded revision;
   * {@code record.modified:RESULTS_STANDARDS,UPDATE_AUDIT_INFO,STOCKING_STANDARD_UNIT_ID} otherwise.
   */
  public void touchSsu(long ssuId, Long revisionCount, UserContext user) {
    if (revisionCount == null) {
      throw new BusinessRuleException(
          RevisionCheck.modified("RESULTS_STANDARDS", "UPDATE_AUDIT_INFO", "STOCKING_STANDARD_UNIT_ID"));
    }
    LockedWrite.update("the.stocking_standard_unit").where("stocking_standard_unit_id", ssuId)
        .revision(revisionCount).by(user)
        .onConflict(RevisionCheck.modified("RESULTS_STANDARDS", "UPDATE_AUDIT_INFO", "STOCKING_STANDARD_UNIT_ID"))
        .execute(jdbc);
  }

  /** {@code RESULTS_STOCKING_ECOLOGY.add} ({@code se_seq}); BEC_REGION_CODE left NULL. */
  public void insertEcology(long openingId, long ssuId, BecFields b, UserContext user) {
    long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.se_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.stocking_ecology (stocking_ecology_id, opening_id, stocking_standard_unit_id,"
            + " bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral, "
            + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :opening, :ssu, :zone, :subzone, :variant, :phase,"
            + " :series, :type, :seral, " + AuditColumns.INSERT_VALUES + ")",
        bec(AuditColumns.forInsert(user).addValue("id", id).addValue("opening", openingId).addValue("ssu", ssuId), b));
    audit.record("STOCKING_ECOLOGY", "I", null, ecologyRow(ssuId));
  }

  /**
   * {@code RESULTS_STOCKING_ECOLOGY.change}, keyed by SU: the seven BEC values, update user/time, revision + 1.
   * Legacy had no row-count check; register R7: a stale revision is "record modified".
   */
  public void updateEcology(long ssuId, long revisionCount, BecFields b, UserContext user) {
    Map<String, Object> before = ecologyRow(ssuId);
    LockedWrite.update("the.stocking_ecology")
        .set("bgc_zone_code", nul(b.bgcZoneCode())).set("bgc_subzone_code", nul(b.bgcSubzoneCode()))
        .set("bgc_variant", nul(b.bgcVariant())).set("bgc_phase", nul(b.bgcPhase()))
        .set("bec_site_series", nul(b.becSiteSeriesCd())).set("bec_site_type", nul(b.becSiteSeriesPhaseCd()))
        .set("bec_seral", nul(b.becSeral()))
        .where("stocking_standard_unit_id", ssuId).revision(revisionCount).by(user).execute(jdbc);
    audit.record("STOCKING_ECOLOGY", "U", before, ecologyRow(ssuId));
  }

  /**
   * RESULTS_311_APP_VAR.REMOVE steps 3, 7, 8, 9: comment links, ecology (by revision when one exists), the SU
   * geometry ({@code RESULTS_STOCKING_STANDARD_GEOM.init / remove} at the revision just read, geometry audit; legacy
   * appended its record.modified2 to the error, so the save rolled back), the SSU.
   */
  public void removeSu(long ssuId, long revisionCountSsu, Long revisionCountSe) {
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssuId);
    // Steps 2 and 4 deleted SILVICULTURE_COMMENT through links already gone: a no-op, the comments stay (legacy).
    jdbc.update("DELETE FROM the.stocking_comment_link WHERE stocking_standard_unit_id = :ssu", p);
    Map<String, Object> se = ecologyRow(ssuId);
    if (se != null) {
      LockedWrite d = LockedWrite.delete("the.stocking_ecology").where("stocking_standard_unit_id", ssuId);
      if (revisionCountSe != null) d.revision(revisionCountSe);
      d.execute(jdbc);
      audit.record("STOCKING_ECOLOGY", "D", se, null);
    }
    List<Long> geometry = jdbc.queryForList(GEOMETRY_REVISION, p, Long.class);
    if (!geometry.isEmpty() && geometry.get(0) != null) {
      geoAudit.beforeDelete(GeoTable.STOCKING_STANDARD_GEOMETRY, ssuId);
      RevisionCheck.requireOneRow(jdbc.update(DELETE_GEOMETRY,
          new MapSqlParameterSource("ssu", ssuId).addValue("rc", geometry.get(0))));
    }
    Map<String, Object> before = ssuRowForUpdate(ssuId);
    LockedWrite.delete("the.stocking_standard_unit").where("stocking_standard_unit_id", ssuId)
        .revision(revisionCountSsu)
        .onConflict(RevisionCheck.modified("RESULTS_312_SS_AMEND_RQST", "REMOVE_AMENDED_SU", "STOCKING_STANDARD_UNIT"))
        .execute(jdbc);
    audit.record("STOCKING_STANDARD_UNIT", "D", before, null);
  }

  // ── rationale comment (RESULTS_UPSERT_RATIONALE_CMT) ─────────────────

  /**
   * {@code RESULTS_UPSERT_RATIONALE_CMT}: no id inserts an 'SU' / 'STOCKING' comment and its
   * STOCKING_COMMENT_LINK; an id with text updates it (no revision check); an id with no text deletes the link
   * and the comment. A row count other than 1 is the legacy keyed "record modified". The update and delete are
   * limited to a comment linked to this SU (legacy keyed the comment by id only).
   *
   * @return the comment id now held for the SU; null after a delete (legacy kept the removed id in its session
   *     container, so the next Save Comment failed with "record modified": fixed)
   */
  public Long upsertRationale(long ssuId, String text, Long commentId, UserContext user) {
    if (commentId == null) {
      long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.silvc_seq.NEXTVAL FROM dual", Long.class);
      jdbc.update("INSERT INTO the.silviculture_comment (silviculture_comment_id, comment_date,"
              + " silv_comment_source_code, silv_comment_type_code, comment_text, " + AuditColumns.INSERT_COLUMNS
              + ") VALUES (:id, SYSDATE, 'SU', 'STOCKING', :text, " + AuditColumns.INSERT_VALUES + ")",
          AuditColumns.forInsert(user).addValue("id", id).addValue("text", text));
      jdbc.update("INSERT INTO the.stocking_comment_link (silviculture_comment_id, stocking_standard_unit_id)"
          + " VALUES (:id, :ssu)", new MapSqlParameterSource("id", id).addValue("ssu", ssuId));
      return id;
    }
    MapSqlParameterSource p = new MapSqlParameterSource("id", commentId).addValue("ssu", ssuId)
        .addValue("text", text).addValue("user", user.userId());
    String linked = " AND EXISTS (SELECT 1 FROM the.stocking_comment_link l WHERE l.silviculture_comment_id ="
        + " :id AND l.stocking_standard_unit_id = :ssu)";
    if (text == null || text.isEmpty()) {
      RevisionCheck.requireOneRow(jdbc.update("DELETE FROM the.stocking_comment_link WHERE silviculture_comment_id"
              + " = :id AND stocking_standard_unit_id = :ssu", p),
          RevisionCheck.modified("SILVICULTURE_COMMENT", "RESULTS_SILVICULTURE_COMMENT", "REMOVE"));
      RevisionCheck.requireOneRow(jdbc.update("DELETE FROM the.silviculture_comment WHERE silviculture_comment_id"
              + " = :id", p),
          RevisionCheck.modified("SILVICULTURE_COMMENT", "RESULTS_SILVICULTURE_COMMENT", "REMOVE"));
      return null;
    }
    RevisionCheck.requireOneRow(jdbc.update("UPDATE the.silviculture_comment SET comment_date = SYSDATE,"
            + " silv_comment_source_code = 'SU', silv_comment_type_code = 'STOCKING', comment_text = :text,"
            + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE silviculture_comment_id = :id" + linked, p),
        RevisionCheck.modified("SILVICULTURE_COMMENT", "RESULTS_SILVICULTURE_COMMENT", "CHANGE"));
    return commentId;
  }

  // ── helpers ──────────────────────────────────────────────────────────

  Map<String, Object> ssuRow(long id) {
    List<Map<String, Object>> r = jdbc.queryForList(
        "SELECT * FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = :id",
        new MapSqlParameterSource("id", id));
    return r.isEmpty() ? null : r.get(0);
  }

  private Map<String, Object> ssuRowForUpdate(long id) {
    List<Map<String, Object>> r = jdbc.queryForList(
        "SELECT * FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = :id FOR UPDATE",
        new MapSqlParameterSource("id", id));
    if (r.isEmpty()) throw new BusinessRuleException(RevisionCheck.modified2());
    return r.get(0);
  }

  private Map<String, Object> ecologyRow(long ssuId) {
    List<Map<String, Object>> r = jdbc.queryForList(
        "SELECT * FROM the.stocking_ecology WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssuId));
    return r.isEmpty() ? null : r.get(0);
  }

  private static MapSqlParameterSource bec(MapSqlParameterSource p, BecFields b) {
    return p.addValue("zone", nul(b.bgcZoneCode())).addValue("subzone", nul(b.bgcSubzoneCode()))
        .addValue("variant", nul(b.bgcVariant())).addValue("phase", nul(b.bgcPhase()))
        .addValue("series", nul(b.becSiteSeriesCd())).addValue("type", nul(b.becSiteSeriesPhaseCd()))
        .addValue("seral", nul(b.becSeral()));
  }

  /** The derived pct of {@code RESULTS_STOCKING_STANDARD_UNIT.add}: a regime with a NULL pct gives 5. */
  static BigDecimal maxSoil(BigDecimal regimeId, BigDecimal pct) {
    return regimeId != null && pct == null ? DEFAULT_MAX_SOIL : pct;
  }

  private int count(String sql, MapSqlParameterSource p) {
    Integer n = jdbc.queryForObject(sql, p, Integer.class);
    return n == null ? 0 : n;
  }

  /** A NUMBER as the screen showed it ({@code 12.5}, {@code 5}); '' for NULL. */
  static String text(BigDecimal n) {
    if (n == null) return "";
    BigDecimal s = n.stripTrailingZeros();
    return (s.scale() < 0 ? s.setScale(0) : s).toPlainString();
  }

  static Long longOrNull(Object o) {
    return o == null ? null : ((Number) o).longValue();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  static String nul(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
