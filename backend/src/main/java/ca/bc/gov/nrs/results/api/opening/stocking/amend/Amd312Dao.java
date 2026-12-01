package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.FspLink;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Layer;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Species;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Su;
import ca.bc.gov.nrs.results.api.opening.stocking.common.FspIdList;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of the RESULTS312 packages (RESULTS_312_SS_AMEND_RQST,
 * RESULTS_312_SUB_LAYERS_AMD, RESULTS_312_SUB_SPECIES_AMD, RESULTS_COPY_STND_LAYER
 * 'RESULTS312', the *_AMD entity packages, RESULTS_STANDARDS.create_layer_spp_*_amd)
 * and the functions they call. Every insert/update/delete of an audited
 * *_AMD table is followed by {@link AuditService#record} with the full rows,
 * where the legacy trigger would have fired (docs/audit.md).
 */
@Repository
class Amd312Dao {

  /** The 10 data columns of STOCKING_LAYER[_AMD], in legacy order. */
  static final List<String> LAYER_COLUMNS = List.of("target_stocking", "min_horizontal_distance",
      "min_pref_stocking_standard", "min_stocking_standard", "residual_basal_area", "min_post_spacing",
      "max_post_spacing", "max_conifer", "hght_relative_to_comp", "tree_size_unit_code");

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final OpeningWriteSupport writes;
  private final ValidateBgc validateBgc;

  Amd312Dao(NamedParameterJdbcTemplate jdbc, AuditService audit, OpeningWriteSupport writes) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.writes = writes;
    this.validateBgc = new ValidateBgc(jdbc);
  }

  // ── reads ────────────────────────────────────────────────────────────

  /**
   * RESULTS_GET_AMENDMENT_NUMBER: the opening's latest amendment number while
   * it is AMD or SUB; null otherwise (or with no OPENING_AMENDMENT_HISTORY row).
   */
  Integer amendmentNumber(long openingId) {
    Number n = jdbc.queryForObject("SELECT MAX(h.opening_amendment_number) FROM the.opening_amendment_history h,"
            + " the.opening o WHERE o.opening_id = :id AND o.opening_status_code IN ('AMD','SUB')"
            + " AND o.opening_id = h.opening_id",
        new MapSqlParameterSource("id", openingId), Number.class);
    return n == null ? null : n.intValue();
  }

  /** RESULTS_312 GET step 2 (OPENING), plus the status. Null when the opening does not exist. */
  OpeningRow opening(long openingId) {
    List<OpeningRow> rows = jdbc.query("SELECT opening_status_code, revision_count, open_category_code, approve_date"
            + " FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new OpeningRow(rs.getString("opening_status_code"), rs.getLong("revision_count"),
            nz(rs.getString("open_category_code")), date(rs.getTimestamp("approve_date"))));
    return rows.isEmpty() ? null : rows.get(0);
  }

  record OpeningRow(String statusCode, long revisionCount, String openCategoryCode, LocalDate approveDate) {}

  /** GET step 7: submitted by / date of the opening's latest OPENING_AMENDMENT_HISTORY row. */
  String[] submitted(long openingId) {
    List<String[]> rows = jdbc.query("SELECT submitted_by_userid, submitted_date FROM the.opening_amendment_history"
            + " WHERE opening_id = :id AND opening_amendment_number = (SELECT MAX(opening_amendment_number)"
            + " FROM the.opening_amendment_history WHERE opening_id = :id)",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new String[] {nz(rs.getString(1)), text(rs.getTimestamp(2))});
    return rows.isEmpty() ? new String[] {"", ""} : rows.get(0);
  }

  /** RESULTS_312_SS_AMEND_RQST.GET cursor: every amended SU of the opening, ORDER BY standards_unit_id. */
  List<Su> sus(long openingId) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", openingId);
    Map<Long, Map<String, Long>> layers = layerPivot(openingId);
    return jdbc.query("SELECT ssua.stocking_standard_unit_id, ssua.standards_unit_id, ssua.net_area,"
            + " ssua.max_allow_soil_disturbance_pct, sr.standards_regime_id, sr.standards_regime_name,"
            + " sr.expiry_date, sr.standards_objective, sr.geographic_description, sr.additional_standards,"
            + " ssua.regen_obligation_ind, ssua.regen_delay_offset_yrs, ssua.free_growing_early_offset_yrs,"
            + " ssua.free_growing_late_offset_yrs, ssua.no_regen_early_offset_yrs, ssua.no_regen_late_offset_yrs,"
            + " ssua.amendment_rationale_comment, ssua.variance_ind, ssua.revision_count revision_count_ssua,"
            + " ssu.revision_count revision_count_ssu, sea.stocking_ecology_id, sea.revision_count revision_count_se,"
            + " sea.bgc_zone_code, sea.bgc_subzone_code, sea.bgc_variant, sea.bgc_phase, sea.bec_site_series,"
            + " sea.bec_site_type, sea.bec_seral,"
            // RESULTS_GET_COMMENT(NULL, ssu)
            + " CASE WHEN EXISTS (SELECT 1 FROM the.stocking_comment_link l"
            + "   WHERE l.stocking_standard_unit_id = ssua.stocking_standard_unit_id) THEN 'Y' ELSE 'N' END comment_yn,"
            // RESULTS_MILESTONES_DECLARED(ssu)
            + " CASE WHEN EXISTS (SELECT 1 FROM the.stocking_milestone m"
            + "   WHERE m.stocking_standard_unit_id = ssua.stocking_standard_unit_id AND m.declared_date IS NOT NULL)"
            + "   THEN 'Y' ELSE 'N' END stds_regime_id_display_only,"
            // RESULTS_MILESTONES_REGEN_DATE(ssu)
            + " (SELECT MAX(m.due_late_date) FROM the.stocking_milestone m"
            + "   WHERE m.stocking_standard_unit_id = ssua.stocking_standard_unit_id"
            + "   AND m.silv_milestone_type_code = 'RG') regen_date"
            + " FROM the.stocking_standard_unit_amd ssua"
            + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = ssua.stocking_standard_unit_id"
            + " LEFT JOIN the.standards_regime sr ON sr.standards_regime_id = ssua.standards_regime_id"
            + " LEFT JOIN the.stocking_ecology_amd sea ON sea.stocking_standard_unit_id = ssua.stocking_standard_unit_id"
            + " WHERE ssua.opening_id = :id ORDER BY ssua.standards_unit_id",
        p, (rs, i) -> {
          long id = rs.getLong("stocking_standard_unit_id");
          return new Su(id, nz(rs.getString("standards_unit_id")), num(rs.getBigDecimal("net_area")),
              num(rs.getBigDecimal("max_allow_soil_disturbance_pct")), num(rs.getBigDecimal("standards_regime_id")),
              nz(rs.getString("standards_regime_name")), text(rs.getTimestamp("expiry_date")),
              nz(rs.getString("standards_objective")), nz(rs.getString("geographic_description")),
              nz(rs.getString("additional_standards")), nz(rs.getString("regen_obligation_ind")),
              num(rs.getBigDecimal("regen_delay_offset_yrs")), num(rs.getBigDecimal("free_growing_early_offset_yrs")),
              num(rs.getBigDecimal("free_growing_late_offset_yrs")), num(rs.getBigDecimal("no_regen_early_offset_yrs")),
              num(rs.getBigDecimal("no_regen_late_offset_yrs")), nz(rs.getString("amendment_rationale_comment")),
              nz(rs.getString("variance_ind")), rs.getString("comment_yn"), rs.getString("stds_regime_id_display_only"),
              text(rs.getTimestamp("regen_date")),
              new BecFields(rs.getString("bgc_zone_code"), rs.getString("bgc_subzone_code"),
                  rs.getString("bgc_variant"), rs.getString("bgc_phase"), rs.getString("bec_site_series"),
                  rs.getString("bec_site_type"), rs.getString("bec_seral")),
              lng(rs.getBigDecimal("stocking_ecology_id")), lng(rs.getBigDecimal("revision_count_ssua")),
              lng(rs.getBigDecimal("revision_count_se")), lng(rs.getBigDecimal("revision_count_ssu")),
              layers.getOrDefault(id, Map.of()));
        });
  }

  /**
   * The GET cursor's {@code lyr} pivot of STOCKING_LAYER_AMD (by the layer's
   * opening id): ids of layers 1..4, and the I layer id only when the SU has
   * no 1..4 layer (legacy layer_single_id).
   */
  Map<Long, Map<String, Long>> layerPivot(long openingId) {
    Map<Long, Map<String, Long>> byCode = new LinkedHashMap<>();
    jdbc.query("SELECT stocking_standard_unit_id, stocking_layer_code, stocking_layer_id FROM the.stocking_layer_amd"
            + " WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), rs -> {
          Map<String, Long> m = byCode.computeIfAbsent(rs.getLong(1), k -> new TreeMap<>());
          String code = rs.getString(2);
          long layerId = rs.getLong(3);
          if (code != null) m.merge(code, layerId, Math::max);
        });
    Map<Long, Map<String, Long>> out = new LinkedHashMap<>();
    byCode.forEach((ssu, m) -> {
      Map<String, Long> ids = new TreeMap<>();
      for (String c : List.of("1", "2", "3", "4")) {
        if (m.containsKey(c)) ids.put(c, m.get(c));
      }
      if (ids.isEmpty() && m.containsKey("I")) ids.put("I", m.get("I"));
      out.put(ssu, ids);
    });
    return out;
  }

  /** RESULTS_312_SUB_LAYERS_AMD.GET: the SU's layer of that code, or null (legacy record.invalid, not shown). */
  Layer layer(long ssuId, String code) {
    List<Layer> rows = jdbc.query("SELECT stocking_layer_id, stocking_layer_code, " + String.join(", ", LAYER_COLUMNS)
            + ", revision_count FROM the.stocking_layer_amd WHERE stocking_standard_unit_id = :ssu"
            + " AND stocking_layer_code = :code ORDER BY stocking_layer_id",
        new MapSqlParameterSource("ssu", ssuId).addValue("code", code),
        (rs, i) -> new Layer(rs.getLong("stocking_layer_id"), rs.getString("stocking_layer_code"),
            num(rs.getBigDecimal("target_stocking")), num(rs.getBigDecimal("min_horizontal_distance")),
            num(rs.getBigDecimal("min_pref_stocking_standard")), num(rs.getBigDecimal("min_stocking_standard")),
            num(rs.getBigDecimal("residual_basal_area")), num(rs.getBigDecimal("min_post_spacing")),
            num(rs.getBigDecimal("max_post_spacing")), num(rs.getBigDecimal("max_conifer")),
            num(rs.getBigDecimal("hght_relative_to_comp")), nz(rs.getString("tree_size_unit_code")),
            rs.getLong("revision_count")));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** RESULTS_312_SUB_SPECIES_AMD.GET: preferred ('Y') or acceptable ('N') species, ORDER BY species_order. */
  List<Species> species(long layerId, String preferredInd) {
    return jdbc.query("SELECT sls.silv_tree_species_code, sls.silv_tree_species_code || ' - '"
            + " || UPPER(stsc.description) species_description, sls.min_height, sls.revision_count"
            + " FROM the.stocking_layer_species_amd sls JOIN the.silv_tree_species_code stsc"
            + " ON stsc.silv_tree_species_code = sls.silv_tree_species_code"
            + " WHERE sls.stocking_layer_id = :id AND sls.preferred_ind = :pref ORDER BY sls.species_order",
        new MapSqlParameterSource("id", layerId).addValue("pref", preferredInd),
        (rs, i) -> new Species(rs.getString(1), rs.getString(2), num(rs.getBigDecimal(3)), rs.getLong(4)));
  }

  /** The min heights of every species of a layer (preferred first), for the copy-to-layer-4 rule. */
  List<String> speciesMinHeights(long layerId) {
    return jdbc.query("SELECT min_height FROM the.stocking_layer_species_amd WHERE stocking_layer_id = :id"
            + " ORDER BY DECODE(preferred_ind, 'Y', 0, 1), species_order",
        new MapSqlParameterSource("id", layerId), (rs, i) -> num(rs.getBigDecimal(1)));
  }

  /** RESULTS_STOCKING_LAYER_AMD.VALIDATE_REMOVE counts: [preferred, acceptable (preferred_ind != 'Y' or NULL)]. */
  long[] speciesCounts(long layerId) {
    return jdbc.queryForObject("SELECT NVL(SUM(DECODE(preferred_ind, 'Y', 1, 0)), 0),"
            + " NVL(SUM(DECODE(preferred_ind, 'Y', 0, 1)), 0) FROM the.stocking_layer_species_amd"
            + " WHERE stocking_layer_id = :id",
        new MapSqlParameterSource("id", layerId), (rs, i) -> new long[] {rs.getLong(1), rs.getLong(2)});
  }

  /** The SU of an amended layer (null when the layer is gone). */
  Long layerSu(long layerId) {
    List<Long> v = jdbc.queryForList("SELECT stocking_standard_unit_id FROM the.stocking_layer_amd"
        + " WHERE stocking_layer_id = :id", new MapSqlParameterSource("id", layerId), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /**
   * RESULTS_STOCKING_LAYER_SPP_AMD.VALIDATE: rows of the layer with that code,
   * either in the same list (other than the row being edited:
   * {@code code != NVL(old,'!')}) or in the other list.
   */
  boolean speciesInList(long layerId, String code, String preferredInd, String excludeOld) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_layer_species_amd WHERE stocking_layer_id = :id"
            + " AND silv_tree_species_code = :code AND preferred_ind = :pref"
            + (excludeOld == null ? "" : " AND silv_tree_species_code != NVL(:old, '!')"),
        new MapSqlParameterSource("id", layerId).addValue("code", code).addValue("pref", preferredInd)
            .addValue("old", excludeOld), Integer.class);
    return n != null && n > 0;
  }

  /** REMOVE_EDITS: live FOREST_COVER rows of the SU. */
  int forestCoverCount(long ssuId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.forest_cover WHERE stocking_standard_unit_id = :id",
        new MapSqlParameterSource("id", ssuId), Integer.class);
    return n == null ? 0 : n;
  }

  /** STOCKING_MILESTONE rows of a (live) SU, for RESULTS_MILESTONES derive/declared helpers. */
  List<Amd312Milestones.Row> milestones(long ssuId) {
    return jdbc.query("SELECT silv_milestone_type_code, early_offset_years, late_offset_years, declare_ind,"
            + " declared_date, declared_userid FROM the.stocking_milestone WHERE stocking_standard_unit_id = :id",
        new MapSqlParameterSource("id", ssuId),
        (rs, i) -> new Amd312Milestones.Row(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
            rs.getString(4), date(rs.getTimestamp(5)), rs.getString(6)));
  }

  /** A STANDARDS_REGIME row (null when not found). */
  Regime regime(long regimeId) {
    List<Regime> rows = jdbc.query("SELECT r.standards_regime_id, r.standards_regime_name,"
            + " r.standards_regime_status_code, r.effective_date, r.expiry_date, r.regen_obligation_ind,"
            + " r.regen_delay_offset_yrs, r.free_growing_early_offset_yrs, r.free_growing_late_offset_yrs,"
            + " r.no_regen_early_offset_yrs, r.no_regen_late_offset_yrs, r.additional_standards,"
            + " (SELECT COUNT(*) FROM the.standards_regime_client rc WHERE rc.standards_regime_id = r.standards_regime_id)"
            + " number_of_clients FROM the.standards_regime r WHERE r.standards_regime_id = :id",
        new MapSqlParameterSource("id", regimeId),
        (rs, i) -> new Regime(rs.getLong(1), nz(rs.getString(2)), rs.getString(3), date(rs.getTimestamp(4)),
            date(rs.getTimestamp(5)), rs.getString(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9),
            rs.getBigDecimal(10), rs.getBigDecimal(11), nz(rs.getString(12)), rs.getLong(13)));
    return rows.isEmpty() ? null : rows.get(0);
  }

  record Regime(long id, String name, String statusCode, LocalDate effectiveDate, LocalDate expiryDate,
      String regenObligationInd, BigDecimal regenDelayOffsetYrs, BigDecimal freeGrowEarlyOffsetYrs,
      BigDecimal freeGrowLateOffsetYrs, BigDecimal noRegenEarlyOffsetYrs, BigDecimal noRegenLateOffsetYrs,
      String additionalStandards, long numberOfClients) {}

  /** edit_ssid c_ssid_client. */
  boolean regimeHasClient(long regimeId, String clientNumber) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.standards_regime_client WHERE standards_regime_id = :id"
        + " AND client_number = :client", new MapSqlParameterSource("id", regimeId).addValue("client", clientNumber),
        Integer.class);
    return n != null && n > 0;
  }

  /** edit_ssid c_ssid_org: the admin district is covered by the regime's org units (district, region, or an HQ). */
  boolean regimeCoversDistrict(long regimeId, Long adminDistrictNo) {
    if (adminDistrictNo == null) return false;
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.org_unit ou WHERE ou.org_unit_no = :d AND ("
            + " ou.rollup_region_no IN (SELECT srou.org_unit_no FROM the.standards_regime_org_unit srou"
            + "   WHERE srou.standards_regime_id = :id)"
            + " OR :d IN (SELECT srou.org_unit_no FROM the.standards_regime_org_unit srou"
            + "   WHERE srou.standards_regime_id = :id)"
            + " OR ou.rollup_dist_no IN (SELECT srou.org_unit_no FROM the.standards_regime_org_unit srou"
            + "   WHERE srou.standards_regime_id = :id)"
            + " OR 'H' IN (SELECT o2.org_level_code FROM the.standards_regime_org_unit srou, the.org_unit o2"
            + "   WHERE srou.standards_regime_id = :id AND srou.org_unit_no = o2.org_unit_no))",
        new MapSqlParameterSource("id", regimeId).addValue("d", adminDistrictNo), Integer.class);
    return n != null && n > 0;
  }

  /**
   * edit_standard_amd opening_cur: the opening joined to its prime
   * CUT_BLOCK_OPEN_ADMIN and CUT_BLOCK (the loop keeps the last row; no prime
   * licence leaves every value NULL).
   */
  EditOpening editOpening(long openingId) {
    List<EditOpening> rows = jdbc.query("SELECT o.admin_district_no, o.open_category_code, c.opening_gross_area,"
            + " cb.sp_exempt_ind, o.approve_date FROM the.opening o"
            + " JOIN the.cut_block_open_admin c ON c.opening_id = o.opening_id AND c.opening_prime_licence_ind = 'Y'"
            + " LEFT JOIN the.cut_block cb ON cb.cb_skey = c.cb_skey WHERE o.opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new EditOpening(lng(rs.getBigDecimal(1)), rs.getString(2), rs.getBigDecimal(3), rs.getString(4),
            date(rs.getTimestamp(5))));
    return rows.isEmpty() ? new EditOpening(null, null, null, null, null) : rows.get(rows.size() - 1);
  }

  record EditOpening(Long adminDistrictNo, String openCategoryCode, BigDecimal openingGrossArea, String spExemptInd,
      LocalDate approveDate) {}

  /** edit_standard_amd standard_unit_exist_cur: the amended SU with that label (first row), or null. */
  Long amdSuByLabel(long openingId, String standardsUnitId) {
    List<Long> v = jdbc.queryForList("SELECT stocking_standard_unit_id FROM the.stocking_standard_unit_amd"
            + " WHERE opening_id = :id AND standards_unit_id = :su",
        new MapSqlParameterSource("id", openingId).addValue("su", standardsUnitId), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /**
   * edit_standard_amd net_area_cur: {@code SUM(NVL(net_area,0)) + p_net_area}
   * over the opening's other amended SUs. SUM over no rows is NULL, so the
   * total is NULL (legacy: the gross-area total never fails for a lone SU).
   */
  BigDecimal totalNetArea(long openingId, Long ssuId, BigDecimal netArea) {
    BigDecimal others = jdbc.queryForObject("SELECT SUM(NVL(net_area, 0)) FROM the.stocking_standard_unit_amd"
            + " WHERE opening_id = :id AND (stocking_standard_unit_id != :ssu OR :ssu IS NULL)",
        new MapSqlParameterSource("id", openingId).addValue("ssu", ssuId), BigDecimal.class);
    return others == null || netArea == null ? null : others.add(netArea);
  }

  /**
   * The SU's current regime in a table: {@code found} false when there is no
   * row (edit_standard_amd standard_amd_exists_cur / standard_exists_cur,
   * edit_ssid prev_standard_cur).
   */
  PriorRegime regimeOf(String table, long ssuId) {
    List<PriorRegime> rows = jdbc.query("SELECT standards_regime_id FROM the." + table
            + " WHERE stocking_standard_unit_id = :id",
        new MapSqlParameterSource("id", ssuId), (rs, i) -> new PriorRegime(true, lng(rs.getBigDecimal(1))));
    return rows.isEmpty() ? new PriorRegime(false, null) : rows.get(0);
  }

  record PriorRegime(boolean found, Long regimeId) {}

  /** The spatial-required inputs: RESULTS_GET_SPATIAL_RQRD_DATE(cat,'OPENING'), RESULTS_GET_SP_SPATIAL_DATE, SYSDATE. */
  SpatialDates spatialDates(long openingId, String category) {
    return jdbc.queryForObject("SELECT (SELECT spatial_required_date FROM the.opening_spatial_requirement"
            + "   WHERE open_category_code = :cat AND NVL(business_area_description, ' ') = 'OPENING'"
            + "   AND ROWNUM = 1) req,"
            + " (SELECT MAX(update_timestamp) FROM the.opening_map_image WHERE opening_id = :id"
            + "   AND silv_map_category_code = 'SP' AND xml_render_complete_ind = 'Y') sp,"
            + " SYSDATE now FROM dual",
        new MapSqlParameterSource("id", openingId).addValue("cat", category),
        (rs, i) -> new SpatialDates(dt(rs.getTimestamp("req")), dt(rs.getTimestamp("sp")), dt(rs.getTimestamp("now"))));
  }

  record SpatialDates(LocalDateTime required, LocalDateTime spatialEntry, LocalDateTime now) {}

  /** RESULTS_OPENING.OPENING_TENURE_MANDATORY-style check: the category is in OPEN_CATEGORY_SITE_PLAN_CODE. */
  boolean sitePlanCategory(String category) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.open_category_site_plan_code"
        + " WHERE open_category_site_plan_code = :c", new MapSqlParameterSource("c", category), Integer.class);
    return n != null && n != 0;
  }

  /**
   * RESULTS_VALIDATE_BGC: the shared {@link ValidateBgc}. Kept on the DAO so the
   * RESULTS312 rules reach every table read through one seam.
   */
  BecFields validateBgc(BecFields in) {
    return validateBgc.validate(in);
  }

  /**
   * RESULTS_GET_FSP_ID_LIST (first 4 XREF rows in access order, then sorted)
   * with RESULTS_FSP_AMD_NUM (MAX amendment in APP/INE; none read as "0" by
   * the legacy Java caller).
   */
  List<FspLink> fspLinks(Long regimeId) {
    if (regimeId == null) return List.of();
    List<FspLink> all = jdbc.query("SELECT x.fsp_id, (SELECT MAX(f.fsp_amendment_number) FROM the.forest_stewardship_plan f"
            + " WHERE f.fsp_id = x.fsp_id AND f.fsp_status_code IN ('APP','INE')) amd"
            + " FROM the.fsp_standards_regime_xref x WHERE x.standards_regime_id = :id ORDER BY x.ROWID",
        new MapSqlParameterSource("id", regimeId), (rs, i) -> {
          String amd = rs.getString(2);
          return new FspLink(rs.getString(1), amd == null ? "0" : amd);
        });
    return FspIdList.firstFourSorted(all, l -> Long.parseLong(l.fspId()));
  }

  // ── writes: STOCKING_STANDARD_UNIT_AMD ──────────────────────────────

  /** RESULTS_STOCKING_STANDARD_AMD.ADD with SSU_SEQ and the default max soil disturbance (5). Returns the id. */
  long insertSu(SuValues v, UserContext user) {
    long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.ssu_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.stocking_standard_unit_amd (stocking_standard_unit_id, opening_id, standards_unit_id,"
            + " standards_regime_id, net_area, max_allow_soil_disturbance_pct, variance_ind, regen_delay_offset_yrs,"
            + " regen_obligation_ind, no_regen_early_offset_yrs, no_regen_late_offset_yrs,"
            + " free_growing_early_offset_yrs, free_growing_late_offset_yrs, amendment_rationale_comment, "
            + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :opening, :su, :regime, :net, NVL(:pct, 5), :variance,"
            + " :delay, :ind, :nrEarly, :nrLate, :fgEarly, :fgLate, :rationale, " + AuditColumns.INSERT_VALUES + ")",
        suParams(v, AuditColumns.forInsert(user)).addValue("id", id).addValue("opening", v.openingId())
            .addValue("variance", v.varianceInd()));
    audit.record("STOCKING_STANDARD_UNIT_AMD", "I", null, readSu(id));
    return id;
  }

  /**
   * RESULTS_STOCKING_STANDARD_AMD.CHANGE with every setter called (SAVE_SU
   * update / SAVE): {@code WHERE id AND revision_count}. Legacy never read
   * the error (register R7, fixed: a stale revision is "record modified").
   */
  void updateSu(long ssuId, long revisionCount, SuValues v, UserContext user) {
    Map<String, Object> before = writes.lockRow("the.stocking_standard_unit_amd", "stocking_standard_unit_id", ssuId);
    LockedWrite.update("the.stocking_standard_unit_amd")
        .set("standards_regime_id", v.standardsRegimeId())
        .set("standards_unit_id", v.standardsUnitId())
        .set("net_area", v.netArea())
        .set("max_allow_soil_disturbance_pct", v.maxAllowSoilDistPct())
        .set("variance_ind", v.varianceInd())
        .set("regen_delay_offset_yrs", v.regenDelayOffsetYrs())
        .set("regen_obligation_ind", v.regenObligationInd())
        .set("no_regen_early_offset_yrs", v.noRegenEarlyOffsetYrs())
        .set("no_regen_late_offset_yrs", v.noRegenLateOffsetYrs())
        .set("free_growing_early_offset_yrs", v.freeGrowEarlyOffsetYrs())
        .set("free_growing_late_offset_yrs", v.freeGrowLateOffsetYrs())
        .set("amendment_rationale_comment", v.amendmentRationaleComment())
        .where("stocking_standard_unit_id", ssuId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
    audit.record("STOCKING_STANDARD_UNIT_AMD", "U", before, readSu(ssuId));
  }

  /**
   * RESULTS_312_SS_AMEND_RQST.SAVE's CHANGE: the setters it calls (not
   * regime, net area or soil disturbance; standards_unit_id included).
   */
  void updateSuObligation(long ssuId, long revisionCount, SuValues v, UserContext user) {
    Map<String, Object> before = writes.lockRow("the.stocking_standard_unit_amd", "stocking_standard_unit_id", ssuId);
    LockedWrite.update("the.stocking_standard_unit_amd")
        .set("standards_unit_id", v.standardsUnitId())
        .set("amendment_rationale_comment", v.amendmentRationaleComment())
        .set("free_growing_early_offset_yrs", v.freeGrowEarlyOffsetYrs())
        .set("free_growing_late_offset_yrs", v.freeGrowLateOffsetYrs())
        .set("no_regen_early_offset_yrs", v.noRegenEarlyOffsetYrs())
        .set("no_regen_late_offset_yrs", v.noRegenLateOffsetYrs())
        .set("regen_delay_offset_yrs", v.regenDelayOffsetYrs())
        .set("regen_obligation_ind", v.regenObligationInd())
        .set("variance_ind", "Y")
        .where("stocking_standard_unit_id", ssuId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
    audit.record("STOCKING_STANDARD_UNIT_AMD", "U", before, readSu(ssuId));
  }

  /**
   * The layer/species packages' flag update: {@code variance_ind = 'Y'} by SU
   * id with no revision check; the layer package also bumps the revision, the
   * species package does not. Neither sets update_userid/timestamp. A row
   * count other than 1 is {@code record.modified2} (propagated in legacy).
   */
  void flagSuAmended(long ssuId, boolean bumpRevision) {
    Map<String, Object> before = writes.readRow("the.stocking_standard_unit_amd", "stocking_standard_unit_id", ssuId);
    LockedWrite w = LockedWrite.update("the.stocking_standard_unit_amd").set("variance_ind", "Y")
        .where("stocking_standard_unit_id", ssuId);
    if (bumpRevision) w.setSql("revision_count", "revision_count + 1");
    w.execute(jdbc);
    audit.record("STOCKING_STANDARD_UNIT_AMD", "U", before, readSu(ssuId));
  }

  /** The current SSU_AMD row (upper-case columns), or null. */
  Map<String, Object> readSu(long ssuId) {
    return writes.readRow("the.stocking_standard_unit_amd", "stocking_standard_unit_id", ssuId);
  }

  record SuValues(long openingId, String standardsUnitId, Long standardsRegimeId, BigDecimal netArea,
      BigDecimal maxAllowSoilDistPct, String varianceInd, BigDecimal regenDelayOffsetYrs, String regenObligationInd,
      BigDecimal noRegenEarlyOffsetYrs, BigDecimal noRegenLateOffsetYrs, BigDecimal freeGrowEarlyOffsetYrs,
      BigDecimal freeGrowLateOffsetYrs, String amendmentRationaleComment) {}

  private static MapSqlParameterSource suParams(SuValues v, MapSqlParameterSource p) {
    return p.addValue("su", v.standardsUnitId()).addValue("regime", v.standardsRegimeId()).addValue("net", v.netArea())
        .addValue("pct", v.maxAllowSoilDistPct()).addValue("delay", v.regenDelayOffsetYrs())
        .addValue("ind", v.regenObligationInd()).addValue("nrEarly", v.noRegenEarlyOffsetYrs())
        .addValue("nrLate", v.noRegenLateOffsetYrs()).addValue("fgEarly", v.freeGrowEarlyOffsetYrs())
        .addValue("fgLate", v.freeGrowLateOffsetYrs()).addValue("rationale", v.amendmentRationaleComment());
  }

  // ── writes: STOCKING_ECOLOGY_AMD ────────────────────────────────────

  /** RESULTS_STOCKING_ECOLOGY_AMD.ADD (SE_SEQ when no id; bec_region_code never set). */
  void insertEcology(Long ecologyId, long openingId, long ssuId, BecFields b, UserContext user) {
    long id = ecologyId != null ? ecologyId
        : jdbc.getJdbcTemplate().queryForObject("SELECT the.se_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.stocking_ecology_amd (stocking_ecology_id, opening_id, stocking_standard_unit_id,"
            + " bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral, "
            + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :opening, :ssu, :zone, :subzone, :variant, :phase,"
            + " :series, :type, :seral, " + AuditColumns.INSERT_VALUES + ")",
        bec(AuditColumns.forInsert(user), b).addValue("id", id).addValue("opening", openingId).addValue("ssu", ssuId));
    audit.record("STOCKING_ECOLOGY_AMD", "I", null,
        writes.readRow("the.stocking_ecology_amd", "stocking_ecology_id", id));
  }

  /**
   * RESULTS_STOCKING_ECOLOGY_AMD.CHANGE: keyed by the SU id and revision, no
   * row-count check in legacy. With no loaded revision (no ecology row) the
   * update matched nothing and the BEC edits were dropped; kept. A stale
   * revision is "record modified" (R7).
   */
  void updateEcology(long ssuId, Long revisionCount, BecFields b, UserContext user) {
    if (revisionCount == null) return;
    List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM the.stocking_ecology_amd"
        + " WHERE stocking_standard_unit_id = :id FOR UPDATE", new MapSqlParameterSource("id", ssuId));
    LockedWrite.update("the.stocking_ecology_amd")
        .set("bgc_zone_code", nullIfEmpty(b.bgcZoneCode()))
        .set("bgc_subzone_code", nullIfEmpty(b.bgcSubzoneCode()))
        .set("bgc_variant", nullIfEmpty(b.bgcVariant()))
        .set("bgc_phase", nullIfEmpty(b.bgcPhase()))
        .set("bec_site_series", nullIfEmpty(b.becSiteSeriesCd()))
        .set("bec_site_type", nullIfEmpty(b.becSiteSeriesPhaseCd()))
        .set("bec_seral", nullIfEmpty(b.becSeral()))
        .where("stocking_standard_unit_id", ssuId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
    List<Map<String, Object>> after = jdbc.queryForList("SELECT * FROM the.stocking_ecology_amd"
        + " WHERE stocking_standard_unit_id = :id", new MapSqlParameterSource("id", ssuId));
    for (int i = 0; i < Math.min(before.size(), after.size()); i++) {
      audit.record("STOCKING_ECOLOGY_AMD", "U", before.get(i), after.get(i));
    }
  }

  private static MapSqlParameterSource bec(MapSqlParameterSource p, BecFields b) {
    return p.addValue("zone", nullIfEmpty(b.bgcZoneCode())).addValue("subzone", nullIfEmpty(b.bgcSubzoneCode()))
        .addValue("variant", nullIfEmpty(b.bgcVariant())).addValue("phase", nullIfEmpty(b.bgcPhase()))
        .addValue("series", nullIfEmpty(b.becSiteSeriesCd())).addValue("type", nullIfEmpty(b.becSiteSeriesPhaseCd()))
        .addValue("seral", nullIfEmpty(b.becSeral()));
  }

  // ── writes: layers and species ──────────────────────────────────────

  /** RESULTS_STOCKING_LAYER_SPP_AMD.REMOVE_SU then RESULTS_STOCKING_LAYER_AMD.REMOVE_SU: all layers and species of an SU. */
  void deleteLayersOfSu(long ssuId) {
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssuId);
    List<Map<String, Object>> species = jdbc.queryForList("SELECT * FROM the.stocking_layer_species_amd"
        + " WHERE stocking_layer_id IN (SELECT stocking_layer_id FROM the.stocking_layer_amd"
        + " WHERE stocking_standard_unit_id = :ssu) FOR UPDATE", p);
    // Audit identifiers read the layer, so they are computed before the rows go.
    species.forEach(r -> audit.record("STOCKING_LAYER_SPECIES_AMD", "D", r, null));
    jdbc.update("DELETE FROM the.stocking_layer_species_amd WHERE stocking_layer_id IN (SELECT stocking_layer_id"
        + " FROM the.stocking_layer_amd WHERE stocking_standard_unit_id = :ssu)", p);
    List<Map<String, Object>> layers = jdbc.queryForList("SELECT * FROM the.stocking_layer_amd"
        + " WHERE stocking_standard_unit_id = :ssu FOR UPDATE", p);
    layers.forEach(r -> audit.record("STOCKING_LAYER_AMD", "D", r, null));
    jdbc.update("DELETE FROM the.stocking_layer_amd WHERE stocking_standard_unit_id = :ssu", p);
  }

  /** RESULTS_STOCKING_LAYER_AMD.ADD (SL_SEQ when no id). Values are in {@link #LAYER_COLUMNS} order. Returns the id. */
  long insertLayer(Long layerId, long openingId, long ssuId, String code, List<Object> values, UserContext user) {
    long id = layerId != null ? layerId
        : jdbc.getJdbcTemplate().queryForObject("SELECT the.sl_seq.NEXTVAL FROM dual", Long.class);
    MapSqlParameterSource p = AuditColumns.forInsert(user).addValue("id", id).addValue("ssu", ssuId)
        .addValue("opening", openingId).addValue("code", code);
    for (int i = 0; i < LAYER_COLUMNS.size(); i++) p.addValue("c" + i, values.get(i));
    jdbc.update("INSERT INTO the.stocking_layer_amd (stocking_layer_id, stocking_standard_unit_id, opening_id,"
            + " stocking_layer_code, " + String.join(", ", LAYER_COLUMNS) + ", " + AuditColumns.INSERT_COLUMNS
            + ") VALUES (:id, :ssu, :opening, :code, :c0, :c1, :c2, :c3, :c4, :c5, :c6, :c7, :c8, :c9, "
            + AuditColumns.INSERT_VALUES + ")", p);
    audit.record("STOCKING_LAYER_AMD", "I", null, readLayer(id));
    return id;
  }

  /**
   * RESULTS_STOCKING_LAYER_AMD.CHANGE (all data setters called): data columns
   * only, by id and revision. Legacy never propagated the error (R7, fixed).
   */
  void updateLayer(long layerId, long revisionCount, List<Object> values, UserContext user) {
    Map<String, Object> before = writes.lockRow("the.stocking_layer_amd", "stocking_layer_id", layerId);
    LockedWrite w = LockedWrite.update("the.stocking_layer_amd");
    for (int i = 0; i < LAYER_COLUMNS.size(); i++) w.set(LAYER_COLUMNS.get(i), values.get(i));
    w.where("stocking_layer_id", layerId).revision(revisionCount).by(user).execute(jdbc);
    audit.record("STOCKING_LAYER_AMD", "U", before, readLayer(layerId));
  }

  Map<String, Object> readLayer(long layerId) {
    return writes.readRow("the.stocking_layer_amd", "stocking_layer_id", layerId);
  }

  /** The SU's layers of the given codes ('I' / '1'..'4'), as full rows. */
  List<Map<String, Object>> layersOfSu(long ssuId) {
    return jdbc.queryForList("SELECT * FROM the.stocking_layer_amd WHERE stocking_standard_unit_id = :ssu"
        + " ORDER BY stocking_layer_code DESC", new MapSqlParameterSource("ssu", ssuId));
  }

  /** Recode a layer (convert): {@code stocking_layer_code}, user, SYSDATE, revision+1, no revision check. */
  void recodeLayer(long layerId, String code, UserContext user) {
    Map<String, Object> before = writes.lockRow("the.stocking_layer_amd", "stocking_layer_id", layerId);
    LockedWrite.update("the.stocking_layer_amd").set("stocking_layer_code", code).setSql("revision_count",
        "revision_count + 1").where("stocking_layer_id", layerId).by(user).execute(jdbc);
    audit.record("STOCKING_LAYER_AMD", "U", before, readLayer(layerId));
  }

  /** Delete a layer and its species (convert to single). */
  void deleteLayer(long layerId) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", layerId);
    List<Map<String, Object>> species = jdbc.queryForList("SELECT * FROM the.stocking_layer_species_amd"
        + " WHERE stocking_layer_id = :id FOR UPDATE", p);
    species.forEach(r -> audit.record("STOCKING_LAYER_SPECIES_AMD", "D", r, null));
    jdbc.update("DELETE FROM the.stocking_layer_species_amd WHERE stocking_layer_id = :id", p);
    Map<String, Object> layer = writes.lockRow("the.stocking_layer_amd", "stocking_layer_id", layerId);
    audit.record("STOCKING_LAYER_AMD", "D", layer, null);
    jdbc.update("DELETE FROM the.stocking_layer_amd WHERE stocking_layer_id = :id", p);
  }

  /**
   * RESULTS_STOCKING_LAYER_SPP_AMD.ADD: {@code species_order = NVL(MAX,0)+1}
   * within (layer, preferred_ind), revision 1.
   */
  void insertSpecies(long layerId, String code, String preferredInd, BigDecimal minHeight, UserContext user) {
    MapSqlParameterSource p = AuditColumns.forInsert(user).addValue("layer", layerId).addValue("code", code)
        .addValue("pref", preferredInd).addValue("height", minHeight);
    jdbc.update("INSERT INTO the.stocking_layer_species_amd (stocking_layer_id, silv_tree_species_code, min_height,"
        + " species_order, preferred_ind, " + AuditColumns.INSERT_COLUMNS + ") VALUES (:layer, :code, :height,"
        + " (SELECT NVL(MAX(species_order), 0) + 1 FROM the.stocking_layer_species_amd WHERE stocking_layer_id = :layer"
        + " AND preferred_ind = :pref), :pref, " + AuditColumns.INSERT_VALUES + ")", p);
    audit.record("STOCKING_LAYER_SPECIES_AMD", "I", null, readSpecies(layerId, code));
  }

  /**
   * RESULTS_STOCKING_LAYER_SPP_AMD.CHANGE: min_height and preferred_ind by
   * (layer, code, revision); the code is never updated. Legacy never
   * propagated the error (R7, fixed).
   */
  void updateSpecies(long layerId, String code, long revisionCount, String preferredInd, BigDecimal minHeight,
      UserContext user) {
    Map<String, Object> before = readSpecies(layerId, code);
    LockedWrite.update("the.stocking_layer_species_amd").set("min_height", minHeight).set("preferred_ind", preferredInd)
        .where("stocking_layer_id", layerId).where("silv_tree_species_code", code).revision(revisionCount).by(user)
        .execute(jdbc);
    audit.record("STOCKING_LAYER_SPECIES_AMD", "U", before, readSpecies(layerId, code));
  }

  /**
   * RESULTS_STOCKING_LAYER_SPP_AMD.REMOVE: delete by (layer, code, revision).
   * Its "reorder" update filtered on the deleted code, so it never matched a
   * row: the remaining species keep their gaps (kept, nothing to run).
   */
  void deleteSpecies(long layerId, String code, long revisionCount) {
    Map<String, Object> before = readSpecies(layerId, code);
    if (before != null) audit.record("STOCKING_LAYER_SPECIES_AMD", "D", before, null);
    LockedWrite.delete("the.stocking_layer_species_amd").where("stocking_layer_id", layerId)
        .where("silv_tree_species_code", code).revision(revisionCount).execute(jdbc);
  }

  Map<String, Object> readSpecies(long layerId, String code) {
    List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM the.stocking_layer_species_amd"
            + " WHERE stocking_layer_id = :id AND silv_tree_species_code = :code",
        new MapSqlParameterSource("id", layerId).addValue("code", code));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** The species of a layer as full rows, ordered as the legacy INSERT ... SELECT read them. */
  List<Map<String, Object>> speciesRows(long layerId) {
    return jdbc.queryForList("SELECT * FROM the.stocking_layer_species_amd WHERE stocking_layer_id = :id",
        new MapSqlParameterSource("id", layerId));
  }

  /** Copy one species row to another layer, keeping its species_order (copy_layers_312). */
  void copySpecies(long targetLayerId, Map<String, Object> s, UserContext user) {
    jdbc.update("INSERT INTO the.stocking_layer_species_amd (stocking_layer_id, species_order, silv_tree_species_code,"
            + " preferred_ind, min_height, " + AuditColumns.INSERT_COLUMNS + ") VALUES (:layer, :ord, :code, :pref,"
            + " :height, " + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("layer", targetLayerId).addValue("ord", s.get("SPECIES_ORDER"))
            .addValue("code", s.get("SILV_TREE_SPECIES_CODE")).addValue("pref", s.get("PREFERRED_IND"))
            .addValue("height", s.get("MIN_HEIGHT")));
    audit.record("STOCKING_LAYER_SPECIES_AMD", "I", null,
        readSpecies(targetLayerId, (String) s.get("SILV_TREE_SPECIES_CODE")));
  }

  /** copy_layers_312, empty target: recode and refill it from the focus (revision+1, no check). */
  void refillLayer(long targetLayerId, String code, Map<String, Object> focus, UserContext user) {
    Map<String, Object> before = writes.lockRow("the.stocking_layer_amd", "stocking_layer_id", targetLayerId);
    LockedWrite w = LockedWrite.update("the.stocking_layer_amd").set("stocking_layer_code", code);
    for (String c : LAYER_COLUMNS) w.set(c, focus.get(c.toUpperCase(java.util.Locale.ROOT)));
    w.setSql("revision_count", "revision_count + 1").where("stocking_layer_id", targetLayerId).by(user).execute(jdbc);
    audit.record("STOCKING_LAYER_AMD", "U", before, readLayer(targetLayerId));
  }

  /** The regime's layers (ORDER BY layer id) for create_layer_spp_regime_amd. */
  List<Map<String, Object>> regimeLayers(long regimeId) {
    return jdbc.queryForList("SELECT srl.* FROM the.standards_regime_layer srl WHERE srl.standards_regime_id = :id"
        + " ORDER BY srl.standards_regime_id, srl.standards_regime_layer_id", new MapSqlParameterSource("id", regimeId));
  }

  /** A regime layer's species ORDER BY species code. */
  List<Map<String, Object>> regimeLayerSpecies(long regimeLayerId) {
    return jdbc.queryForList("SELECT silv_tree_species_code, preferred_ind, min_height"
            + " FROM the.standards_regime_layer_species WHERE standards_regime_layer_id = :id"
            + " ORDER BY silv_tree_species_code", new MapSqlParameterSource("id", regimeLayerId));
  }

  // ── writes: SU and amendment removal ────────────────────────────────

  /**
   * REMOVE_AMENDED_SU steps 3-5 after the layers: ecology by (SU, revision),
   * the amendment geometry row if any (by the revision just read, so it
   * always matches), then the SU by (id, revision) with the keyed
   * "record modified".
   */
  void deleteSu(long ssuId, Long revisionCountSe, long revisionCountSsua) {
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssuId);
    if (revisionCountSe != null) {
      List<Map<String, Object>> eco = jdbc.queryForList("SELECT * FROM the.stocking_ecology_amd"
          + " WHERE stocking_standard_unit_id = :ssu AND revision_count = :rc FOR UPDATE",
          new MapSqlParameterSource("ssu", ssuId).addValue("rc", revisionCountSe));
      eco.forEach(r -> audit.record("STOCKING_ECOLOGY_AMD", "D", r, null));
      LockedWrite.delete("the.stocking_ecology_amd").where("stocking_standard_unit_id", ssuId)
          .revision(revisionCountSe).execute(jdbc);
    }
    // RESULTS_STOCK_STNDRD_AMD_GEOM.INIT/REMOVE: no audit trigger on this table.
    jdbc.update("DELETE FROM the.stocking_standard_amd_geometry WHERE stocking_standard_unit_id = :ssu", p);
    Map<String, Object> su = readSu(ssuId);
    if (su != null) audit.record("STOCKING_STANDARD_UNIT_AMD", "D", su, null);
    LockedWrite.delete("the.stocking_standard_unit_amd").where("stocking_standard_unit_id", ssuId)
        .revision(revisionCountSsua)
        .onConflict(ca.bc.gov.nrs.results.api.opening.write.RevisionCheck.modified("RESULTS_312_SS_AMEND_RQST",
            "REMOVE_AMENDED_SU", "STOCKING_STANDARD_UNIT_AMD"))
        .execute(jdbc);
  }

  /**
   * RESULTS_312_SS_AMEND_RQST.REMOVE steps 1-7 (auditing off): every *_AMD row
   * of the opening, the amendment's stocking history snapshots, and its
   * OPENING_AMENDMENT_HISTORY row (so the next amendment reuses the number).
   */
  void deleteAmendment(long openingId, int amendmentNumber) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", openingId).addValue("n", amendmentNumber);
    jdbc.update("DELETE FROM the.stocking_layer_species_amd WHERE stocking_layer_id IN (SELECT stocking_layer_id"
        + " FROM the.stocking_layer_amd WHERE opening_id = :id)", p);
    jdbc.update("DELETE FROM the.stocking_layer_amd WHERE opening_id = :id", p);
    jdbc.update("DELETE FROM the.stocking_ecology_amd WHERE opening_id = :id", p);
    jdbc.update("DELETE FROM the.stocking_standard_amd_geometry WHERE stocking_standard_unit_id IN"
        + " (SELECT stocking_standard_unit_id FROM the.stocking_standard_unit_amd WHERE opening_id = :id)", p);
    jdbc.update("DELETE FROM the.stocking_standard_unit_amd WHERE opening_id = :id", p);
    String events = " WHERE EXISTS (SELECT 1 FROM the.stocking_event_history h WHERE h.opening_id = :id"
        + " AND h.opening_amendment_number = :n AND h.stocking_event_history_id = a.stocking_event_history_id)";
    jdbc.update("DELETE FROM the.stocking_layer_species_archive a" + events, p);
    jdbc.update("DELETE FROM the.stocking_layer_archive a" + events, p);
    jdbc.update("DELETE FROM the.stocking_ecology_archive a" + events, p);
    jdbc.update("DELETE FROM the.stocking_standard_geom_archive a" + events, p);
    jdbc.update("DELETE FROM the.stocking_standard_unit_archive a" + events, p);
    jdbc.update("DELETE FROM the.stocking_event_history WHERE opening_id = :id AND opening_amendment_number = :n", p);
    jdbc.update("DELETE FROM the.opening_amendment_history WHERE opening_id = :id AND opening_amendment_number = :n",
        p);
  }

  /**
   * REMOVE step 8 (auditing back on): {@code UPDATE opening SET status 'APP'}
   * with the revision check; 0 rows is
   * {@code record.modified:RESULTS_312_SS_AMEND_RQST,REMOVE,OPENING}. The
   * OPENING trigger audits the status change under the DEL event.
   */
  void reopenAsApproved(long openingId, long revisionCount, UserContext user) {
    List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM the.opening WHERE opening_id = :id FOR UPDATE",
        new MapSqlParameterSource("id", openingId));
    LockedWrite.update("the.opening").set("opening_status_code", "APP").where("opening_id", openingId)
        .revision(revisionCount).by(user)
        .onConflict(ca.bc.gov.nrs.results.api.opening.write.RevisionCheck.modified("RESULTS_312_SS_AMEND_RQST",
            "REMOVE", "OPENING"))
        .execute(jdbc);
    audit.record("OPENING", "U", rows.isEmpty() ? null : rows.get(0),
        writes.readRow("the.opening", "opening_id", openingId));
  }

  // ── helpers ──────────────────────────────────────────────────────────

  static String nz(String s) {
    return s == null ? "" : s;
  }

  static String nullIfEmpty(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  /** A NUMBER as text, as the legacy beans showed it ("" for NULL, no trailing zeros). */
  static String num(BigDecimal b) {
    if (b == null) return "";
    BigDecimal s = b.stripTrailingZeros();
    return s.scale() < 0 ? s.setScale(0).toPlainString() : s.toPlainString();
  }

  /** SIL_DATE_CONVERSION.CONVERT_TO_CHAR: yyyy-MM-dd, "" for NULL. */
  static String text(Timestamp t) {
    return t == null ? "" : t.toLocalDateTime().toLocalDate().toString();
  }

  static LocalDate date(Timestamp t) {
    return t == null ? null : t.toLocalDateTime().toLocalDate();
  }

  private static LocalDateTime dt(Timestamp t) {
    return t == null ? null : t.toLocalDateTime();
  }

  private static Long lng(BigDecimal b) {
    return b == null ? null : b.longValue();
  }
}
