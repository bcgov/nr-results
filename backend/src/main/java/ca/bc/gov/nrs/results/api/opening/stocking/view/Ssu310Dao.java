package ca.bc.gov.nrs.results.api.opening.stocking.view;

import ca.bc.gov.nrs.results.api.opening.stocking.common.FspIdList;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of RESULTS310: {@code RESULTS_310_STOCKING_STDS} GET / GET_SU_LIST / AMENDMENT
 * (nr-mof-db {@code V9.00800}), {@code RESULTS_310_SUB_LAYER} ({@code V9.00801}), the functions the
 * cursor called, {@code RESULTS_OPENING.CREATE_AMENDMENT} ({@code V9.00870}) and
 * {@code RESULTS_201_INBOX_SRCH.SUBMIT_AMENDMENT} ({@code V9.00793}).
 */
@Repository
public class Ssu310Dao {

  /** The opening part of {@code get} plus the current status (RESULTS_GET_OPEN_STATUS). */
  static final String OPENING_SQL = "SELECT o.approve_date, TO_CHAR(o.approve_date, 'YYYY-MM-DD') approve_text,"
      + " o.open_category_code, o.revision_count, o.opening_status_code,"
      + " (SELECT MAX(oah.opening_amendment_number) FROM the.opening_amendment_history oah"
      + " WHERE oah.opening_id = o.opening_id) max_amd"
      + " FROM the.opening o WHERE o.opening_id = :openingId";

  /**
   * The 310 cursor, one row per SSU ordered by STANDARDS_UNIT_ID. Legacy outer-joined the
   * regime attachments and an OAH aggregate and then grouped; the scalar subqueries give the
   * same values (COUNT of attachments, the milestone pivot per SU).
   */
  static final String UNITS_SQL = "SELECT ssu.stocking_standard_unit_id, ssu.standards_unit_id, ssu.net_area,"
      + " TO_CHAR(sr.expiry_date, 'YYYY-MM-DD') expiry_date, ssu.max_allow_soil_disturbance_pct,"
      + " se.bgc_zone_code, se.bgc_subzone_code, se.bgc_variant, se.bgc_phase, se.bec_site_series,"
      + " se.bec_site_type, se.bec_seral,"
      + " (SELECT MIN(DECODE(sm.silv_milestone_type_code, 'NR', 'N', 'Y')) FROM the.stocking_milestone sm"
      + " WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id) regen_obligation_ind,"
      + " sr.standards_regime_name, sr.additional_standards,"
      + " (SELECT MAX(DECODE(sm.silv_milestone_type_code, 'NR', sm.early_offset_years, NULL))"
      + " FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id) nr_early,"
      + " (SELECT MAX(DECODE(sm.silv_milestone_type_code, 'NR', sm.late_offset_years, NULL))"
      + " FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id) nr_late,"
      + " (SELECT MAX(DECODE(sm.silv_milestone_type_code, 'RG', sm.late_offset_years, NULL))"
      + " FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id) rg_delay,"
      + " (SELECT MAX(DECODE(sm.silv_milestone_type_code, 'FG', sm.early_offset_years, NULL))"
      + " FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id) fg_early,"
      + " (SELECT MAX(DECODE(sm.silv_milestone_type_code, 'FG', sm.late_offset_years, NULL))"
      + " FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id) fg_late,"
      + " ssu.revision_count revision_count_ssu, se.stocking_ecology_id, se.revision_count revision_count_se,"
      + " ssu.standards_regime_id,"
      + " (SELECT COUNT(sra.standards_regime_id) FROM the.standards_regime_attachment sra"
      + " WHERE sra.standards_regime_id = ssu.standards_regime_id) attachment_count,"
      // RESULTS_MILESTONES_DECLARED
      + " (SELECT COUNT(*) FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
      + " AND sm.declared_date IS NOT NULL) declared_count,"
      // RESULTS_MILESTONES_REGEN_DATE: the first RG row's due late date (one RG per SU)
      + " (SELECT MIN(TO_CHAR(sm.due_late_date, 'YYYY-MM-DD')) FROM the.stocking_milestone sm"
      + " WHERE sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id AND sm.silv_milestone_type_code = 'RG') regen_date,"
      // RESULTS_GET_COMMENT(NULL, ssu)
      + " (SELECT COUNT(1) FROM the.stocking_comment_link scl"
      + " WHERE scl.stocking_standard_unit_id = ssu.stocking_standard_unit_id) comment_count,"
      // RESULTS_GET_COMMENT_CODE: the first linked comment's type (legacy cursor had no ORDER BY)
      + " (SELECT MIN(sc.silv_comment_type_code) KEEP (DENSE_RANK FIRST ORDER BY scl.ROWID)"
      + " FROM the.silviculture_comment sc, the.stocking_comment_link scl"
      + " WHERE scl.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
      + " AND scl.silviculture_comment_id = sc.silviculture_comment_id) silv_comment_type_cd"
      + " FROM the.stocking_standard_unit ssu"
      + " LEFT JOIN the.stocking_ecology se ON se.opening_id = ssu.opening_id"
      + " AND se.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
      + " LEFT JOIN the.standards_regime sr ON sr.standards_regime_id = ssu.standards_regime_id"
      + " WHERE ssu.opening_id = :openingId"
      + " ORDER BY ssu.standards_unit_id";

  /** {@code RESULTS_GET_SPATIAL_RQRD_DATE(category, 'OPENING')}: the first row fetched. */
  static final String SPATIAL_RQRD_DATE_SQL = "SELECT osr.spatial_required_date FROM the.opening_spatial_requirement osr"
      + " WHERE osr.open_category_code = :category AND NVL(osr.business_area_description, ' ') = 'OPENING'";

  /** {@code RESULTS_GET_SP_SPATIAL_DATE(opening)}: the newest rendered SP map image. */
  static final String SP_SPATIAL_DATE_SQL = "SELECT MAX(omi.update_timestamp) FROM the.opening_map_image omi"
      + " WHERE omi.opening_id = :openingId AND omi.silv_map_category_code = 'SP' AND omi.xml_render_complete_ind = 'Y'";

  /**
   * {@code RESULTS_GET_FSP_ID_LIST(regime)}: {@code ROWNUM < 5} was applied before its ORDER BY,
   * so it took the first four XREF rows in access order (ROWID within the regime) and then
   * sorted them by FSP id (same reading as search.standards).
   */
  static final String FSP_XREF_SQL = "SELECT x.fsp_id FROM the.fsp_standards_regime_xref x"
      + " WHERE x.standards_regime_id = :regimeId ORDER BY x.ROWID";

  /** {@code RESULTS_FSP_AMD_NUM(fsp)}. */
  static final String FSP_AMD_NUM_SQL = "SELECT MAX(f.fsp_amendment_number) FROM the.forest_stewardship_plan f"
      + " WHERE f.fsp_id = :fspId AND f.fsp_status_code IN ('APP', 'INE')";

  /** The FG rows of {@code RESULTS_325_MILESTONES.GET} that milestoneDatesAcceptable() reads. */
  static final String FG_DUE_LATE_SQL = "SELECT ssu.standards_unit_id, TO_CHAR(sm.due_late_date, 'YYYY-MM') due_late"
      + " FROM the.stocking_standard_unit ssu, the.stocking_milestone sm"
      + " WHERE ssu.opening_id = :openingId AND sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
      + " AND sm.silv_milestone_type_code = 'FG'";

  /**
   * {@code RESULTS_310_SUB_LAYER.get_layers}: the layers of one SU with the code description
   * (inner join, no effective-date filter). The SU must belong to the opening (legacy passed
   * only the SU id; the opening filter keeps the read inside the opening the tombstone allowed).
   */
  static final String LAYERS_SQL = "SELECT sl.stocking_layer_id, sl.stocking_layer_code || ' - ' || slc.description layer,"
      + " sl.target_stocking, sl.min_stocking_standard, sl.min_pref_stocking_standard, sl.min_horizontal_distance,"
      + " sl.residual_basal_area, sl.min_post_spacing, sl.max_post_spacing, sl.max_conifer,"
      + " sl.hght_relative_to_comp, sl.tree_size_unit_code"
      + " FROM the.stocking_layer sl, the.stocking_layer_code slc, the.stocking_standard_unit ssu"
      + " WHERE sl.stocking_standard_unit_id = :ssuId AND sl.stocking_layer_code = slc.stocking_layer_code"
      + " AND ssu.stocking_standard_unit_id = sl.stocking_standard_unit_id AND ssu.opening_id = :openingId";

  static final String LAYER_SPECIES_SQL = "SELECT sls.stocking_layer_id, sls.preferred_ind, sls.silv_tree_species_code,"
      + " sls.min_height FROM the.stocking_layer_species sls, the.stocking_layer sl"
      + " WHERE sls.stocking_layer_id = sl.stocking_layer_id AND sl.stocking_standard_unit_id = :ssuId"
      + " ORDER BY sls.stocking_layer_id, sls.species_order";

  // --- RESULTS_OPENING.CREATE_AMENDMENT ------------------------------------------------------

  /** {@code GET_NEXT_AMENDMENT_NUMBER}: NVL(MAX, 0) + 1 (there is no sequence). */
  static final String NEXT_AMD_SQL = "SELECT NVL(MAX(opening_amendment_number), 0) + 1"
      + " FROM the.opening_amendment_history WHERE opening_id = :openingId";

  static final String INSERT_OAH_SQL = "INSERT INTO the.opening_amendment_history (opening_id,"
      + " opening_amendment_number, amendment_userid, amendment_date, submitted_by_userid, app_ent_by_userid,"
      + " approve_date, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:openingId, :amd, :userId, SYSDATE, NULL, NULL, NULL, :userId, SYSDATE, :userId, SYSDATE, 1)";

  static final String SSU_IDS_SQL = "SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
      + " WHERE opening_id = :openingId";

  static final String INSERT_SSU_AMD_SQL = "INSERT INTO the.stocking_standard_unit_amd (stocking_standard_unit_id,"
      + " opening_id, standards_unit_id, standards_regime_id, net_area, max_allow_soil_disturbance_pct, variance_ind,"
      + " regen_delay_offset_yrs, regen_obligation_ind, no_regen_early_offset_yrs, no_regen_late_offset_yrs,"
      + " free_growing_early_offset_yrs, free_growing_late_offset_yrs, amendment_rationale_comment, entry_userid,"
      + " entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT stocking_standard_unit_id, opening_id, standards_unit_id, standards_regime_id, net_area,"
      + " max_allow_soil_disturbance_pct, variance_ind, :rgDelay, :obligationInd, :nrEarly, :nrLate, :fgEarly, :fgLate,"
      + " NULL, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = :ssuId";

  static final String INSERT_SE_AMD_SQL = "INSERT INTO the.stocking_ecology_amd (stocking_ecology_id, opening_id,"
      + " stocking_standard_unit_id, bec_region_code, bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase,"
      + " bec_site_series, bec_site_type, bec_seral, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count)"
      + " SELECT stocking_ecology_id, opening_id, stocking_standard_unit_id, bec_region_code, bgc_zone_code,"
      + " bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral, entry_userid,"
      + " entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_ecology WHERE opening_id = :openingId";

  static final String INSERT_SL_AMD_SQL = "INSERT INTO the.stocking_layer_amd (stocking_layer_id,"
      + " stocking_standard_unit_id, opening_id, stocking_layer_code, target_stocking, residual_basal_area,"
      + " min_horizontal_distance, min_pref_stocking_standard, min_post_spacing, min_stocking_standard,"
      + " max_post_spacing, max_conifer, hght_relative_to_comp, tree_size_unit_code, entry_userid, entry_timestamp,"
      + " update_userid, update_timestamp, revision_count)"
      + " SELECT stocking_layer_id, stocking_standard_unit_id, opening_id, stocking_layer_code, target_stocking,"
      + " residual_basal_area, min_horizontal_distance, min_pref_stocking_standard, min_post_spacing,"
      + " min_stocking_standard, max_post_spacing, max_conifer, hght_relative_to_comp, tree_size_unit_code,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_layer WHERE opening_id = :openingId";

  static final String INSERT_SLS_AMD_SQL = "INSERT INTO the.stocking_layer_species_amd (stocking_layer_id,"
      + " species_order, silv_tree_species_code, preferred_ind, min_height, entry_userid, entry_timestamp,"
      + " update_userid, update_timestamp, revision_count)"
      + " SELECT stocking_layer_id, species_order, silv_tree_species_code, preferred_ind, min_height, entry_userid,"
      + " entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_layer_species WHERE stocking_layer_id IN"
      + " (SELECT stocking_layer_id FROM the.stocking_layer WHERE opening_id = :openingId)";

  /** The last step of CREATE_AMENDMENT: no revision check, but +1. */
  static final String OPENING_TO_AMD_SQL = "UPDATE the.opening SET opening_status_code = 'AMD',"
      + " update_userid = :userId, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :openingId";

  // --- RESULTS_201_INBOX_SRCH.SUBMIT_AMENDMENT ----------------------------------------------

  /** {@code RESULTS_GET_AMENDMENT_NUMBER}: the current amendment, only while AMD / SUB. */
  static final String CURRENT_AMD_SQL = "SELECT MAX(h.opening_amendment_number)"
      + " FROM the.opening_amendment_history h, the.opening o"
      + " WHERE o.opening_id = :openingId AND o.opening_status_code IN ('AMD', 'SUB') AND o.opening_id = h.opening_id";

  /** No revision check; legacy raised "record modified" only on 0 rows. */
  static final String SUBMIT_OAH_SQL = "UPDATE the.opening_amendment_history SET submitted_by_userid = :userId,"
      + " update_userid = :userId, update_timestamp = SYSDATE, submitted_date = SYSDATE,"
      + " revision_count = revision_count + 1"
      + " WHERE opening_id = :openingId AND opening_amendment_number = :amd";

  static final String SUBMIT_OPENING_SQL = "UPDATE the.opening SET opening_status_code = 'SUB',"
      + " revision_count = revision_count + 1, update_userid = :userId, update_timestamp = SYSDATE"
      + " WHERE opening_id = :openingId AND revision_count = :revisionCount";

  private final NamedParameterJdbcTemplate jdbc;

  public Ssu310Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The opening columns of the 310 GET. */
  record OpeningRow(LocalDateTime approveDate, String approveText, String openCategoryCode, Long revisionCount,
      String openingStatusCode, Long maxAmendmentNumber) {}

  /** One raw row of the 310 cursor. */
  record UnitRow(long ssuId, String standardsUnitId, BigDecimal netArea, String expiryDate, BigDecimal maxSoilDist,
      String bgcZoneCode, String bgcSubzoneCode, String bgcVariant, String bgcPhase, String becSiteSeries,
      String becSiteType, String becSeral, String regenObligationInd, String standardsRegimeName,
      String additionalStandards, BigDecimal nrEarly, BigDecimal nrLate, BigDecimal rgDelay, BigDecimal fgEarly,
      BigDecimal fgLate, Long revisionCountSsu, Long stockingEcologyId, Long revisionCountSe, Long standardsRegimeId,
      long attachmentCount, long declaredCount, String regenDate, long commentCount, String silvCommentTypeCd) {}

  /** One STOCKING_LAYER row of the 310 grid (species attached by the service). */
  record LayerRow(long layerId, String layer, BigDecimal targetStocking, BigDecimal minStockingStandard,
      BigDecimal minPrefStockingStandard, BigDecimal minHorizontalDistance, BigDecimal residualBasalArea,
      BigDecimal minPostSpacing, BigDecimal maxPostSpacing, BigDecimal maxConifer, BigDecimal hghtRelativeToComp,
      String treeSizeUnitCode) {}

  /** One STOCKING_LAYER_SPECIES row of an SU's layers, in species order. */
  record LayerSpeciesRow(long layerId, String preferredInd, String code, BigDecimal minHeight) {}

  Optional<OpeningRow> opening(long openingId) {
    return jdbc.query(OPENING_SQL, new MapSqlParameterSource("openingId", openingId),
        (rs, i) -> new OpeningRow(date(rs.getTimestamp(1)), rs.getString(2), rs.getString(3), longOrNull(rs, 4),
            rs.getString(5), longOrNull(rs, 6))).stream().findFirst();
  }

  List<UnitRow> units(long openingId) {
    return jdbc.query(UNITS_SQL, new MapSqlParameterSource("openingId", openingId), (rs, i) -> new UnitRow(
        rs.getLong("stocking_standard_unit_id"), rs.getString("standards_unit_id"), rs.getBigDecimal("net_area"),
        rs.getString("expiry_date"), rs.getBigDecimal("max_allow_soil_disturbance_pct"),
        rs.getString("bgc_zone_code"), rs.getString("bgc_subzone_code"), rs.getString("bgc_variant"),
        rs.getString("bgc_phase"), rs.getString("bec_site_series"), rs.getString("bec_site_type"),
        rs.getString("bec_seral"), rs.getString("regen_obligation_ind"), rs.getString("standards_regime_name"),
        rs.getString("additional_standards"), rs.getBigDecimal("nr_early"), rs.getBigDecimal("nr_late"),
        rs.getBigDecimal("rg_delay"), rs.getBigDecimal("fg_early"), rs.getBigDecimal("fg_late"),
        longOrNull(rs, "revision_count_ssu"), longOrNull(rs, "stocking_ecology_id"),
        longOrNull(rs, "revision_count_se"), longOrNull(rs, "standards_regime_id"), rs.getLong("attachment_count"),
        rs.getLong("declared_count"), rs.getString("regen_date"), rs.getLong("comment_count"),
        rs.getString("silv_comment_type_cd")));
  }

  LocalDateTime spatialRequiredDate(String openCategoryCode) {
    if (openCategoryCode == null) return null;
    List<Timestamp> rows = jdbc.queryForList(SPATIAL_RQRD_DATE_SQL,
        new MapSqlParameterSource("category", openCategoryCode), Timestamp.class);
    return rows.isEmpty() ? null : date(rows.get(0));
  }

  LocalDateTime spSpatialDate(long openingId) {
    return date(jdbc.queryForObject(SP_SPATIAL_DATE_SQL, new MapSqlParameterSource("openingId", openingId),
        Timestamp.class));
  }

  /** RESULTS_GET_FSP_ID_LIST: the first four XREF rows, sorted by FSP id. */
  List<Long> fspIds(long regimeId) {
    List<Long> all = jdbc.queryForList(FSP_XREF_SQL, new MapSqlParameterSource("regimeId", regimeId), Long.class);
    return FspIdList.firstFourSorted(all, Long::longValue);
  }

  /** RESULTS_FSP_AMD_NUM, or null. */
  Long fspAmendmentNumber(long fspId) {
    return jdbc.queryForObject(FSP_AMD_NUM_SQL, new MapSqlParameterSource("fspId", fspId), Long.class);
  }

  /** [standards_unit_id, YYYY-MM] of every FG milestone of the opening. */
  List<String[]> fgDueLate(long openingId) {
    return jdbc.query(FG_DUE_LATE_SQL, new MapSqlParameterSource("openingId", openingId),
        (rs, i) -> new String[] {rs.getString(1), rs.getString(2)});
  }

  List<LayerRow> layers(long openingId, long ssuId) {
    return jdbc.query(LAYERS_SQL, new MapSqlParameterSource("ssuId", ssuId).addValue("openingId", openingId),
        (rs, i) -> new LayerRow(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
            rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9),
            rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getString(12)));
  }

  /** Species of the SU's layers by layer id, in species order. */
  Map<Long, List<LayerSpeciesRow>> layerSpecies(long ssuId) {
    Map<Long, List<LayerSpeciesRow>> out = new LinkedHashMap<>();
    jdbc.query(LAYER_SPECIES_SQL, new MapSqlParameterSource("ssuId", ssuId), rs -> {
      LayerSpeciesRow r = new LayerSpeciesRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4));
      out.computeIfAbsent(r.layerId(), k -> new ArrayList<>()).add(r);
    });
    return out;
  }

  // --- writes -------------------------------------------------------------------------------

  int nextAmendmentNumber(long openingId) {
    Integer n = jdbc.queryForObject(NEXT_AMD_SQL, new MapSqlParameterSource("openingId", openingId), Integer.class);
    return n == null ? 1 : n;
  }

  void insertAmendmentHistory(long openingId, int amendmentNumber, String userId) {
    jdbc.update(INSERT_OAH_SQL, new MapSqlParameterSource("openingId", openingId).addValue("amd", amendmentNumber)
        .addValue("userId", userId));
  }

  List<Long> ssuIds(long openingId) {
    return jdbc.queryForList(SSU_IDS_SQL, new MapSqlParameterSource("openingId", openingId), Long.class);
  }

  void insertSsuAmd(long ssuId, ApprovedSu.Obligations o) {
    jdbc.update(INSERT_SSU_AMD_SQL, new MapSqlParameterSource("ssuId", ssuId)
        .addValue("rgDelay", o.regenDelayOffsetYrs())
        .addValue("obligationInd", o.regenObligationInd())
        .addValue("nrEarly", o.noRegenEarlyOffsetYrs())
        .addValue("nrLate", o.noRegenLateOffsetYrs())
        .addValue("fgEarly", o.fgEarlyOffsetYrs())
        .addValue("fgLate", o.fgLateOffsetYrs()));
  }

  void copyEcologyLayersSpeciesToAmd(long openingId) {
    MapSqlParameterSource p = new MapSqlParameterSource("openingId", openingId);
    jdbc.update(INSERT_SE_AMD_SQL, p);
    jdbc.update(INSERT_SL_AMD_SQL, p);
    jdbc.update(INSERT_SLS_AMD_SQL, p);
  }

  int openingToAmd(long openingId, String userId) {
    return jdbc.update(OPENING_TO_AMD_SQL, new MapSqlParameterSource("openingId", openingId).addValue("userId", userId));
  }

  Integer currentAmendmentNumber(long openingId) {
    return jdbc.queryForObject(CURRENT_AMD_SQL, new MapSqlParameterSource("openingId", openingId), Integer.class);
  }

  int submitAmendmentHistory(long openingId, Integer amendmentNumber, String userId) {
    return jdbc.update(SUBMIT_OAH_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("amd", amendmentNumber).addValue("userId", userId));
  }

  int submitOpening(long openingId, long revisionCount, String userId) {
    return jdbc.update(SUBMIT_OPENING_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("revisionCount", revisionCount).addValue("userId", userId));
  }

  private static LocalDateTime date(Timestamp t) {
    return t == null ? null : t.toLocalDateTime();
  }

  private static Long longOrNull(ResultSet rs, int col) throws SQLException {
    long v = rs.getLong(col);
    return rs.wasNull() ? null : v;
  }

  private static Long longOrNull(ResultSet rs, String col) throws SQLException {
    long v = rs.getLong(col);
    return rs.wasNull() ? null : v;
  }
}
