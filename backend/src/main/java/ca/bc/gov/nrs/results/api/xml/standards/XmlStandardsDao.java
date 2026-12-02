package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDates;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SppRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Every table read and write of the XML standards area that no earlier port already offers
 * (docs/legacy/esf-submissions.md §6, §7 D.7-D.10, §9 C.5, C.8b). Writes follow the legacy row packages
 * ({@code RESULTS_STOCKING_STANDARD_UNIT/_AMD}, {@code RESULTS_STOCKING_ECOLOGY/_AMD}, {@code RESULTS_STOCKING_LAYER/
 * _AMD}, {@code RESULTS_STOCKING_LAYER_SPECIES/_SPP_AMD}, {@code RESULTS_STOCKING_STANDARD_GEOM},
 * {@code RESULTS_STOCK_STNDRD_AMD_GEOM}, {@code RESULTS_MILESTONES.insert_milestone}) with the ids the accumulate
 * step generated, and record every row change the legacy audit triggers recorded. A keyed write that matches no
 * row throws {@link XmlStandardsModifiedException} (register R7). SQL unverified against Oracle (no database in
 * this phase).
 */
@Repository
public class XmlStandardsDao {

  /** {@code results_spatial_util.c_feature_class_skey_su}. */
  static final int FEATURE_CLASS_SKEY_SU = 2408;
  /** {@code MOF_SPATIAL_VALIDATION.C_BCALBERS_SDO_TOLERANCE}. */
  static final String TOLERANCE = "0.0005";
  /** {@code RESULTS_CONSTANTS.C_DEFAULT_MAX_SOIL_DISTURB}. */
  static final BigDecimal DEFAULT_MAX_SOIL = BigDecimal.valueOf(5);

  static final List<String> LAYER_COLUMNS = List.of("target_stocking", "residual_basal_area",
      "min_horizontal_distance", "min_pref_stocking_standard", "min_post_spacing", "min_stocking_standard",
      "max_post_spacing", "max_conifer", "hght_relative_to_comp", "tree_size_unit_code");

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final GeoAudit geoAudit;

  public XmlStandardsDao(NamedParameterJdbcTemplate jdbc, AuditService audit, GeoAudit geoAudit) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.geoAudit = geoAudit;
  }

  // ══ accumulate (§6) ══════════════════════════════════════════════════

  /** An existing SU joined to its ecology row ({@code cur_ssu} / {@code cur_ssu_amd}). */
  public record ExistingSu(long ssuId, long ecologyId, long revisionCount, long ecoRevisionCount) {}

  /**
   * {@code ACCUMULATE_STANDARDS} lookup: the SU of the opening with this label, inner-joined to its ecology row,
   * first row only (no ORDER BY in legacy).
   */
  public Optional<ExistingSu> existingSu(long openingId, String standardsUnitId, boolean amendment) {
    String sfx = amendment ? "_amd" : "";
    List<ExistingSu> rows = jdbc.query("SELECT s.stocking_standard_unit_id, e.stocking_ecology_id,"
            + " s.revision_count, e.revision_count FROM the.stocking_standard_unit" + sfx + " s"
            + " JOIN the.stocking_ecology" + sfx + " e ON e.stocking_standard_unit_id = s.stocking_standard_unit_id"
            + " WHERE s.opening_id = :opening AND s.standards_unit_id = :su",
        new MapSqlParameterSource("opening", openingId).addValue("su", standardsUnitId),
        (rs, i) -> new ExistingSu(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)));
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  public long nextSsuId() {
    return next("ssu_seq");
  }

  public long nextEcologyId() {
    return next("se_seq");
  }

  public long nextLayerId() {
    return next("sl_seq");
  }

  /** {@code cur_layer} / {@code cur_layer_amd}: id and revision of the SU's layer with this code. */
  public Optional<long[]> existingLayer(long ssuId, String code, boolean amendment) {
    if (code == null) return Optional.empty();
    List<long[]> rows = jdbc.query("SELECT stocking_layer_id, revision_count FROM the.stocking_layer"
            + (amendment ? "_amd" : "") + " WHERE stocking_standard_unit_id = :ssu AND stocking_layer_code = :code",
        new MapSqlParameterSource("ssu", ssuId).addValue("code", code),
        (rs, i) -> new long[] {rs.getLong(1), rs.getLong(2)});
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** The species revision lookup (still filtered on preferred_ind, §6 risk 16); last row wins. */
  public Optional<Long> existingSpeciesRevision(long layerId, String code, String preferredInd, boolean amendment) {
    if (code == null || preferredInd == null) return Optional.empty();
    List<Long> rows = jdbc.queryForList("SELECT revision_count FROM the.stocking_layer_species"
            + (amendment ? "_amd" : "") + " WHERE stocking_layer_id = :layer AND silv_tree_species_code = :code"
            + " AND preferred_ind = :pref",
        new MapSqlParameterSource("layer", layerId).addValue("code", code).addValue("pref", preferredInd),
        Long.class);
    return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(rows.size() - 1));
  }

  // ══ classification (RESULTS_OPENING / RESULTS_XML_SUBMISSION helpers) ═

  /** {@code results_opening.is_site_plan}: at least one SU and at least one SU with a regime. */
  public boolean isSitePlan(long openingId) {
    Map<String, Object> r = jdbc.queryForMap("SELECT COUNT(1) su_count, COUNT(standards_regime_id) regime_count"
        + " FROM the.stocking_standard_unit WHERE opening_id = :id", new MapSqlParameterSource("id", openingId));
    return ((Number) r.get("SU_COUNT")).longValue() > 0 && ((Number) r.get("REGIME_COUNT")).longValue() > 0;
  }

  /** An SU of the opening: id, label, regime, net area. */
  public record ExistingSuRow(long ssuId, String standardsUnitId, Long regimeId, BigDecimal netArea,
      long revisionCount) {}

  public List<ExistingSuRow> existingSus(long openingId) {
    return jdbc.query("SELECT stocking_standard_unit_id, standards_unit_id, standards_regime_id, net_area,"
            + " revision_count FROM the.stocking_standard_unit WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new ExistingSuRow(rs.getLong(1), rs.getString(2), longOrNull(rs.getObject(3)),
            rs.getBigDecimal(4), rs.getLong(5)));
  }

  /** The opening's AMD SUs: id, label, revision ({@code delete_standards_amd cur_delete}). */
  public List<ExistingSuRow> existingAmdSus(long openingId) {
    return jdbc.query("SELECT stocking_standard_unit_id, standards_unit_id, standards_regime_id, net_area,"
            + " revision_count FROM the.stocking_standard_unit_amd WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new ExistingSuRow(rs.getLong(1), rs.getString(2), longOrNull(rs.getObject(3)),
            rs.getBigDecimal(4), rs.getLong(5)));
  }

  // ══ validation facts (§7 D.7-D.10) ══════════════════════════════════

  /** {@code opening_cur}: OPENING joined to its prime CBOA and that CBOA's cut block (last row wins). */
  public record OpeningFacts(Long adminDistrictNo, String openCategoryCode, BigDecimal grossArea,
      String spExemptInd, LocalDate approveDate) {
    static final OpeningFacts NONE = new OpeningFacts(null, null, null, null, null);
  }

  public OpeningFacts openingFacts(Long openingId) {
    if (openingId == null) return OpeningFacts.NONE;
    List<OpeningFacts> rows = jdbc.query("SELECT o.admin_district_no, o.open_category_code, c.opening_gross_area,"
            + " cb.sp_exempt_ind, o.approve_date FROM the.opening o"
            + " JOIN the.cut_block_open_admin c ON c.opening_id = o.opening_id AND c.opening_prime_licence_ind = 'Y'"
            + " LEFT JOIN the.cut_block cb ON cb.cb_skey = c.cb_skey WHERE o.opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new OpeningFacts(longOrNull(rs.getObject(1)), rs.getString(2), rs.getBigDecimal(3),
            rs.getString(4), localDate(rs.getTimestamp(5))));
    return rows.isEmpty() ? OpeningFacts.NONE : rows.get(rows.size() - 1);
  }

  /**
   * {@code VALIDATE_STANDARDS cur_appr} precedence 1: empty when the opening does not exist; otherwise its
   * approve date, which can be NULL.
   */
  public Optional<Optional<LocalDate>> openingApproveDate(long openingId) {
    List<Optional<LocalDate>> rows = jdbc.query("SELECT approve_date FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), (rs, i) -> Optional.ofNullable(localDate(rs.getTimestamp(1))));
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** {@code SELECT opening_status_code INTO ...}: no element when the opening does not exist (the status may be NULL). */
  public List<String> openingStatusRows(long openingId) {
    return jdbc.queryForList("SELECT opening_status_code FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), String.class);
  }

  /** {@code results_spatial_util.get_feature_area(geometry, 1)}: hectares to 1 decimal, computed in Oracle. */
  public BigDecimal featureArea1(XmlGeometryValue g) {
    if (g == null) return null;
    return jdbc.queryForObject("SELECT ROUND(ROUND(SDO_GEOM.SDO_AREA(" + XmlGeometryValue.sql("wkt", "srid") + ", "
            + TOLERANCE + ") / 10000, 4), 1) FROM dual",
        new MapSqlParameterSource("wkt", g.wkt()).addValue("srid", g.srid()), BigDecimal.class);
  }

  /** {@code standard_exists_cur} (live) or {@code standard_amd_exists_cur}: found, and the regime. */
  public Optional<Optional<Long>> suRegime(Long ssuId, boolean amendment) {
    if (ssuId == null) return Optional.empty();
    List<Optional<Long>> rows = jdbc.query("SELECT standards_regime_id FROM the.stocking_standard_unit"
            + (amendment ? "_amd" : "") + " WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssuId), (rs, i) -> Optional.ofNullable(longOrNull(rs.getObject(1))));
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** {@code c_max_allow_soil_disturb_pct}: {@code NVL(pct, 0)} of the live SU; empty when not found. */
  public Optional<BigDecimal> existingMaxSoil(Long ssuId) {
    if (ssuId == null) return Optional.empty();
    List<BigDecimal> rows = jdbc.queryForList("SELECT NVL(max_allow_soil_disturbance_pct, 0)"
            + " FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssuId), BigDecimal.class);
    return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
  }

  /** {@code results_get_spatial_rqrd_date(category, 'OPENING')} (first row). */
  public LocalDate spatialRequiredDate(String openCategoryCode) {
    if (openCategoryCode == null) return null;
    List<Timestamp> rows = jdbc.queryForList("SELECT spatial_required_date FROM the.opening_spatial_requirement"
            + " WHERE open_category_code = :cat AND NVL(business_area_description, ' ') = 'OPENING'",
        new MapSqlParameterSource("cat", openCategoryCode), Timestamp.class);
    return rows.isEmpty() ? null : localDate(rows.get(0));
  }

  /** {@code results_get_sp_spatial_date}: the latest rendered SP map image timestamp, or null. */
  public LocalDate spSpatialDate(Long openingId) {
    if (openingId == null) return null;
    List<Timestamp> rows = jdbc.queryForList("SELECT MAX(update_timestamp) FROM the.opening_map_image"
            + " WHERE opening_id = :id AND silv_map_category_code = 'SP' AND xml_render_complete_ind = 'Y'",
        new MapSqlParameterSource("id", openingId), Timestamp.class);
    return rows.isEmpty() ? null : localDate(rows.get(0));
  }

  /** {@code c_regen}: the RG milestone's due late date of the SSU, or null. */
  public LocalDate rgDueLateDate(Long ssuId) {
    if (ssuId == null) return null;
    List<Timestamp> rows = jdbc.queryForList("SELECT due_late_date FROM the.stocking_milestone"
            + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = 'RG'",
        new MapSqlParameterSource("ssu", ssuId), Timestamp.class);
    return rows.isEmpty() ? null : localDate(rows.get(0));
  }

  /** {@code RESULTS_IS_STOCKING_LAYER_CD}: active in STOCKING_LAYER_CODE (case-sensitive; NULL false). */
  public boolean isStockingLayerCode(String code) {
    return activeCode("stocking_layer_code", code);
  }

  /** {@code RESULTS_IS_TREE_SIZE_UNIT_CD}. */
  public boolean isTreeSizeUnitCode(String code) {
    return activeCode("tree_size_unit_code", code);
  }

  /** {@code SIL_IS_SILV_TREE_SPECIES}. */
  public boolean isSilvTreeSpecies(String code) {
    return activeCode("silv_tree_species_code", code);
  }

  /** The live SU has an RG milestone ({@code DECODE(rg.ssu, NULL, NULL, 'Y')}). */
  public boolean hasMilestone(long ssuId, String type) {
    return count("SELECT COUNT(1) FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
        + " AND silv_milestone_type_code = :type", new MapSqlParameterSource("ssu", ssuId).addValue("type", type)) > 0;
  }

  /** {@code results_isRegenerationDeclared}: an RG milestone with declare_ind 'Y'. */
  public boolean regenerationDeclared(long ssuId) {
    return count("SELECT COUNT(1) FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
        + " AND silv_milestone_type_code = 'RG' AND declare_ind = 'Y'", new MapSqlParameterSource("ssu", ssuId)) > 0;
  }

  /** {@code RESULTS_GET_LATEREGEN_OFFSET}: the RG late offset, or null. */
  public Integer lateRegenOffset(long ssuId) {
    List<Integer> rows = jdbc.queryForList("SELECT late_offset_years FROM the.stocking_milestone"
            + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = 'RG'",
        new MapSqlParameterSource("ssu", ssuId), Integer.class);
    return rows.isEmpty() ? null : rows.get(0);
  }

  /**
   * {@code results_isAnyFGDeclared} / {@code results_isAnyFGDeclaredAmd}: the opening of this SU (live or AMD
   * table) has any FG milestone with declare_ind 'Y'.
   */
  public boolean anyFgDeclared(long ssuId, boolean amendment) {
    String t = "the.stocking_standard_unit" + (amendment ? "_amd" : "");
    return count("SELECT COUNT(1) FROM the.stocking_milestone sm, " + t + " ssu"
        + " WHERE ssu.opening_id = (SELECT opening_id FROM " + t + " WHERE stocking_standard_unit_id = :ssu)"
        + " AND sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
        + " AND sm.silv_milestone_type_code = 'FG' AND sm.declare_ind = 'Y'",
        new MapSqlParameterSource("ssu", ssuId)) > 0;
  }

  /** {@code RESULTS_GET_AMENDMENT_NUMBER}: the latest amendment number of an AMD/SUB opening, or null. */
  public Integer amendmentNumber(long openingId) {
    return jdbc.queryForObject("SELECT MAX(h.opening_amendment_number) FROM the.opening_amendment_history h,"
        + " the.opening o WHERE o.opening_id = :id AND o.opening_status_code IN ('AMD', 'SUB')"
        + " AND o.opening_id = h.opening_id", new MapSqlParameterSource("id", openingId), Integer.class);
  }

  /** The SSU ids of the opening with this label ({@code standards_cur}, {@code exists_cur} live half). */
  public List<Long> ssuIdsForLabel(long openingId, String standardsUnitId) {
    return jdbc.queryForList("SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
            + " WHERE opening_id = :id AND standards_unit_id = :su",
        new MapSqlParameterSource("id", openingId).addValue("su", standardsUnitId), Long.class);
  }

  /** A STANDARDS_REGIME's obligation and default offsets ({@code cur_standards} {@code r.*}). */
  public record RegimeOffsets(String regenObligationInd, Integer regenDelay, Integer fgEarly, Integer fgLate,
      Integer nrEarly, Integer nrLate) {
    static final RegimeOffsets NONE = new RegimeOffsets(null, null, null, null, null, null);
  }

  public RegimeOffsets regimeOffsets(Long regimeId) {
    if (regimeId == null) return RegimeOffsets.NONE;
    List<RegimeOffsets> rows = jdbc.query("SELECT regen_obligation_ind, regen_delay_offset_yrs,"
            + " free_growing_early_offset_yrs, free_growing_late_offset_yrs, no_regen_early_offset_yrs,"
            + " no_regen_late_offset_yrs FROM the.standards_regime WHERE standards_regime_id = :id",
        new MapSqlParameterSource("id", regimeId),
        (rs, i) -> new RegimeOffsets(rs.getString(1), intOrNull(rs.getObject(2)), intOrNull(rs.getObject(3)),
            intOrNull(rs.getObject(4)), intOrNull(rs.getObject(5)), intOrNull(rs.getObject(6))));
    return rows.isEmpty() ? RegimeOffsets.NONE : rows.get(0);
  }

  /** The live and AMD SSU ids, live MAX_SOIL and regime among these ids ({@code cur_standards} outer joins). */
  public boolean liveSuExists(long ssuId) {
    return count("SELECT COUNT(1) FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssuId)) > 0;
  }

  public boolean amdSuExists(long ssuId) {
    return count("SELECT COUNT(1) FROM the.stocking_standard_unit_amd WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssuId)) > 0;
  }

  /** The live SU's stored max soil disturbance (no NVL), for the alert 115705 reset. */
  public BigDecimal liveMaxSoil(long ssuId) {
    List<BigDecimal> rows = jdbc.queryForList("SELECT max_allow_soil_disturbance_pct FROM the.stocking_standard_unit"
        + " WHERE stocking_standard_unit_id = :ssu", new MapSqlParameterSource("ssu", ssuId), BigDecimal.class);
    return rows.isEmpty() ? null : rows.get(0);
  }

  public boolean layerExists(long layerId, boolean amendment) {
    return count("SELECT COUNT(1) FROM the.stocking_layer" + (amendment ? "_amd" : "")
        + " WHERE stocking_layer_id = :id", new MapSqlParameterSource("id", layerId)) > 0;
  }

  public boolean speciesExists(long layerId, String code, boolean amendment) {
    return count("SELECT COUNT(1) FROM the.stocking_layer_species" + (amendment ? "_amd" : "")
        + " WHERE stocking_layer_id = :id AND silv_tree_species_code = :code",
        new MapSqlParameterSource("id", layerId).addValue("code", code)) > 0;
  }

  // ══ process_standards writes (§9 C.5) ═══════════════════════════════

  /** {@code delete_standards}: unlink forest cover from the SU before it goes. */
  public void unlinkForestCover(long ssuId, long openingId) {
    jdbc.update("UPDATE the.forest_cover SET stocking_standard_unit_id = NULL"
            + " WHERE stocking_standard_unit_id = :ssu AND opening_id = :opening",
        new MapSqlParameterSource("ssu", ssuId).addValue("opening", openingId));
  }

  /** The live ecology row's revision ({@code results_stocking_ecology.get}), or null. */
  public Long ecologyRevision(long ssuId) {
    List<Long> rows = jdbc.queryForList("SELECT revision_count FROM the.stocking_ecology"
        + " WHERE stocking_standard_unit_id = :ssu", new MapSqlParameterSource("ssu", ssuId), Long.class);
    return rows.isEmpty() ? null : rows.get(0);
  }

  /**
   * {@code delete_standards_amd} for one SU: species and layers ({@code remove_su}), the AMD ecology and geometry
   * when present, then the SSU_AMD by id and revision ({@code results_standards.remove_amd}).
   */
  public void deleteAmdSu(long ssuId, long revisionCount) {
    removeAllLayers(ssuId, true);
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssuId);
    for (Map<String, Object> eco : jdbc.queryForList("SELECT * FROM the.stocking_ecology_amd"
        + " WHERE stocking_standard_unit_id = :ssu FOR UPDATE", p)) {
      jdbc.update("DELETE FROM the.stocking_ecology_amd WHERE stocking_standard_unit_id = :ssu"
          + " AND revision_count = :rc", new MapSqlParameterSource("ssu", ssuId).addValue("rc", eco.get("REVISION_COUNT")));
      audit.record("STOCKING_ECOLOGY_AMD", "D", eco, null);
    }
    jdbc.update("DELETE FROM the.stocking_standard_amd_geometry WHERE stocking_standard_unit_id = :ssu", p);
    Map<String, Object> before = row("SELECT * FROM the.stocking_standard_unit_amd"
        + " WHERE stocking_standard_unit_id = :ssu FOR UPDATE", p);
    int n = jdbc.update("DELETE FROM the.stocking_standard_unit_amd WHERE stocking_standard_unit_id = :ssu"
        + " AND revision_count = :rc", new MapSqlParameterSource("ssu", ssuId).addValue("rc", revisionCount));
    requireOne(n, "STOCKING_STANDARD_UNIT_AMD");
    audit.record("STOCKING_STANDARD_UNIT_AMD", "D", before, null);
  }

  /** {@code results_stocking_standard_unit.add}: the given id; a regime with no max soil gives 5. */
  public void insertSsu(SuRow su, String user) {
    BigDecimal soil = su.regimeId() == null ? su.maxSoil() : su.maxSoil() == null ? DEFAULT_MAX_SOIL : su.maxSoil();
    jdbc.update("INSERT INTO the.stocking_standard_unit (stocking_standard_unit_id, opening_id, standards_unit_id,"
            + " standards_regime_id, net_area, max_allow_soil_disturbance_pct, variance_ind, entry_userid,"
            + " entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:id, :opening, :su,"
            + " :regime, :net, :soil, 'N', :user, SYSDATE, :user, SYSDATE, :rc)",
        new MapSqlParameterSource("id", su.ssuId()).addValue("opening", su.openingId())
            .addValue("su", su.standardsUnitId()).addValue("regime", su.regimeId()).addValue("net", su.netArea())
            .addValue("soil", soil).addValue("user", user).addValue("rc", su.revisionCount()));
    audit.record("STOCKING_STANDARD_UNIT", "I", null, ssuRow(su.ssuId(), false));
  }

  /**
   * {@code results_stocking_standard_unit.change}: the setters that were called (regime, net area, variance); the
   * label always; max soil always written, computed from the (set) regime and pct as {@code add} does.
   *
   * @param setRegime  {@code set_standards_regime_id} called (with {@code regime})
   * @param setNetArea {@code set_net_area} called
   * @param soil       the pct set ({@code set_max_allow_soil_disturb_pct}), or null when not set
   * @param variance   'Y' to set variance_ind, null to keep it
   */
  public void updateSsu(long ssuId, long revisionCount, String standardsUnitId, boolean setRegime, Long regime,
      boolean setNetArea, BigDecimal netArea, BigDecimal soil, String variance, String user) {
    BigDecimal computed = !setRegime || regime == null ? soil : soil == null ? DEFAULT_MAX_SOIL : soil;
    Map<String, Object> before = ssuRow(ssuId, false);
    int n = jdbc.update("UPDATE the.stocking_standard_unit SET"
            + " standards_regime_id = CASE WHEN :setRegime = 'Y' THEN :regime ELSE standards_regime_id END,"
            + " standards_unit_id = :su,"
            + " net_area = CASE WHEN :setNet = 'Y' THEN :net ELSE net_area END,"
            + " max_allow_soil_disturbance_pct = :soil,"
            + " variance_ind = NVL(:variance, variance_ind),"
            + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE stocking_standard_unit_id = :id AND revision_count = :rc",
        new MapSqlParameterSource("setRegime", setRegime ? "Y" : "N").addValue("regime", regime, Types.NUMERIC)
            .addValue("su", standardsUnitId).addValue("setNet", setNetArea ? "Y" : "N")
            .addValue("net", netArea, Types.NUMERIC).addValue("soil", computed, Types.NUMERIC)
            .addValue("variance", variance, Types.VARCHAR).addValue("user", user).addValue("id", ssuId)
            .addValue("rc", revisionCount));
    requireOne(n, "STOCKING_STANDARD_UNIT");
    audit.record("STOCKING_STANDARD_UNIT", "U", before, ssuRow(ssuId, false));
  }

  /** The values written to STOCKING_STANDARD_UNIT_AMD (every setter called in process_standards). */
  public record AmdSuValues(Long regimeId, BigDecimal maxSoil, BigDecimal netArea, Integer fgEarly, Integer fgLate,
      Integer nrEarly, Integer nrLate, Integer regenDelay, String regenObligationInd, String rationale) {}

  /** {@code results_stocking_standard_amd.add}: the given id, {@code NVL(pct, 5)}, variance 'N'. */
  public void insertSsuAmd(SuRow su, AmdSuValues v, String user) {
    jdbc.update("INSERT INTO the.stocking_standard_unit_amd (stocking_standard_unit_id, opening_id,"
            + " standards_unit_id, standards_regime_id, net_area, max_allow_soil_disturbance_pct, variance_ind,"
            + " regen_delay_offset_yrs, regen_obligation_ind, no_regen_early_offset_yrs, no_regen_late_offset_yrs,"
            + " free_growing_early_offset_yrs, free_growing_late_offset_yrs, amendment_rationale_comment,"
            + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
            + " VALUES (:id, :opening, :su, :regime, :net, NVL(:soil, 5), 'N', :delay, :obl, :nrEarly, :nrLate,"
            + " :fgEarly, :fgLate, :rationale, :user, SYSDATE, :user, SYSDATE, :rc)",
        amd(v).addValue("id", su.ssuId()).addValue("opening", su.openingId()).addValue("su", su.standardsUnitId())
            .addValue("user", user).addValue("rc", su.revisionCount()));
    audit.record("STOCKING_STANDARD_UNIT_AMD", "I", null, ssuRow(su.ssuId(), true));
  }

  /** {@code results_stocking_standard_amd.change}: every column, variance 'Y', keyed by id and revision. */
  public void updateSsuAmd(SuRow su, AmdSuValues v, String user) {
    Map<String, Object> before = ssuRow(su.ssuId(), true);
    int n = jdbc.update("UPDATE the.stocking_standard_unit_amd SET standards_regime_id = :regime,"
            + " standards_unit_id = :su, net_area = :net, max_allow_soil_disturbance_pct = :soil, variance_ind = 'Y',"
            + " regen_delay_offset_yrs = :delay, regen_obligation_ind = :obl, no_regen_early_offset_yrs = :nrEarly,"
            + " no_regen_late_offset_yrs = :nrLate, free_growing_early_offset_yrs = :fgEarly,"
            + " free_growing_late_offset_yrs = :fgLate, amendment_rationale_comment = :rationale,"
            + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE stocking_standard_unit_id = :id AND revision_count = :rc",
        amd(v).addValue("su", su.standardsUnitId()).addValue("user", user).addValue("id", su.ssuId())
            .addValue("rc", su.revisionCount()));
    requireOne(n, "STOCKING_STANDARD_UNIT_AMD");
    audit.record("STOCKING_STANDARD_UNIT_AMD", "U", before, ssuRow(su.ssuId(), true));
  }

  private static MapSqlParameterSource amd(AmdSuValues v) {
    return new MapSqlParameterSource().addValue("regime", v.regimeId(), Types.NUMERIC)
        .addValue("soil", v.maxSoil(), Types.NUMERIC).addValue("net", v.netArea(), Types.NUMERIC)
        .addValue("fgEarly", v.fgEarly(), Types.NUMERIC).addValue("fgLate", v.fgLate(), Types.NUMERIC)
        .addValue("nrEarly", v.nrEarly(), Types.NUMERIC).addValue("nrLate", v.nrLate(), Types.NUMERIC)
        .addValue("delay", v.regenDelay(), Types.NUMERIC).addValue("obl", v.regenObligationInd(), Types.VARCHAR)
        .addValue("rationale", v.rationale(), Types.VARCHAR);
  }

  /** {@code results_stocking_ecology(_amd).add}: the given ecology id, revision 1. */
  public void insertEcology(SuRow su, boolean amendment, String user) {
    String t = "the.stocking_ecology" + (amendment ? "_amd" : "");
    jdbc.update("INSERT INTO " + t + " (stocking_ecology_id, opening_id, stocking_standard_unit_id, bgc_zone_code,"
            + " bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral, entry_userid,"
            + " entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:eco, :opening, :ssu,"
            + " :zone, :subzone, :variant, :phase, :series, :type, :seral, :user, SYSDATE, :user, SYSDATE, :rc)",
        bec(su).addValue("eco", su.ecologyId()).addValue("opening", su.openingId()).addValue("ssu", su.ssuId())
            .addValue("user", user).addValue("rc", amendment ? su.ecoRevisionCount() : 1L));
    audit.record(amendment ? "STOCKING_ECOLOGY_AMD" : "STOCKING_ECOLOGY", "I", null, ecologyRow(su.ssuId(), amendment));
  }

  /**
   * {@code results_stocking_ecology(_amd).change}: the seven BEC values, keyed by SU and the accumulated eco
   * revision. Legacy had no row-count check at all; register R7: no row is "record modified".
   */
  public void updateEcology(SuRow su, boolean amendment, String user) {
    String table = amendment ? "STOCKING_ECOLOGY_AMD" : "STOCKING_ECOLOGY";
    Map<String, Object> before = ecologyRow(su.ssuId(), amendment);
    int n = jdbc.update("UPDATE the." + table.toLowerCase(java.util.Locale.ROOT) + " SET bgc_zone_code = :zone,"
            + " bgc_subzone_code = :subzone, bgc_variant = :variant, bgc_phase = :phase, bec_site_series = :series,"
            + " bec_site_type = :type, bec_seral = :seral, update_userid = :user, update_timestamp = SYSDATE,"
            + " revision_count = revision_count + 1 WHERE stocking_standard_unit_id = :ssu AND revision_count = :rc",
        bec(su).addValue("user", user).addValue("ssu", su.ssuId()).addValue("rc", su.ecoRevisionCount()));
    requireOne(n, table);
    audit.record(table, "U", before, ecologyRow(su.ssuId(), amendment));
  }

  private static MapSqlParameterSource bec(SuRow su) {
    return new MapSqlParameterSource().addValue("zone", su.bgcZone(), Types.VARCHAR)
        .addValue("subzone", su.bgcSubzone(), Types.VARCHAR).addValue("variant", su.bgcVariant(), Types.VARCHAR)
        .addValue("phase", su.bgcPhase(), Types.VARCHAR).addValue("series", su.becSiteSeries(), Types.VARCHAR)
        .addValue("type", su.becSiteType(), Types.VARCHAR).addValue("seral", su.becSeral(), Types.VARCHAR);
  }

  /**
   * {@code delete_layers(_amd)}: the SU's layers whose code was not resubmitted for it, each with all its species
   * ({@code remove_layer}), then the layer by id and revision.
   */
  public void deleteLayersNotSubmitted(long ssuId, List<String> submittedCodes, boolean amendment) {
    String sfx = amendment ? "_amd" : "";
    String layerTable = amendment ? "STOCKING_LAYER_AMD" : "STOCKING_LAYER";
    String sppTable = amendment ? "STOCKING_LAYER_SPECIES_AMD" : "STOCKING_LAYER_SPECIES";
    for (Map<String, Object> layer : jdbc.queryForList("SELECT * FROM the.stocking_layer" + sfx
        + " WHERE stocking_standard_unit_id = :ssu", new MapSqlParameterSource("ssu", ssuId))) {
      String code = (String) layer.get("STOCKING_LAYER_CODE");
      // (ssu, code) MINUS the submitted (ssu, code); set operators treat NULLs as equal.
      if (submittedCodes.contains(code)) continue;
      long layerId = ((Number) layer.get("STOCKING_LAYER_ID")).longValue();
      MapSqlParameterSource p = new MapSqlParameterSource("layer", layerId);
      for (Map<String, Object> s : jdbc.queryForList("SELECT * FROM the.stocking_layer_species" + sfx
          + " WHERE stocking_layer_id = :layer FOR UPDATE", p)) {
        audit.record(sppTable, "D", s, null);
      }
      jdbc.update("DELETE FROM the.stocking_layer_species" + sfx + " WHERE stocking_layer_id = :layer", p);
      int n = jdbc.update("DELETE FROM the.stocking_layer" + sfx + " WHERE stocking_layer_id = :layer"
          + " AND revision_count = :rc", p.addValue("rc", layer.get("REVISION_COUNT")));
      requireOne(n, layerTable);
      audit.record(layerTable, "D", layer, null);
    }
  }

  /** {@code results_stocking_layer(_amd).add} with the accumulated id and revision. */
  public void insertLayer(LayerRow l, boolean amendment, String user) {
    MapSqlParameterSource p = layerParams(l).addValue("user", user).addValue("rc", l.revisionCount());
    jdbc.update("INSERT INTO the.stocking_layer" + (amendment ? "_amd" : "") + " (stocking_layer_id,"
        + " stocking_standard_unit_id, opening_id, stocking_layer_code, " + String.join(", ", LAYER_COLUMNS)
        + ", entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:id, :ssu,"
        + " :opening, :code, :c0, :c1, :c2, :c3, :c4, :c5, :c6, :c7, :c8, :c9, :user, SYSDATE, :user, SYSDATE,"
        + " :rc)", p);
    audit.record(amendment ? "STOCKING_LAYER_AMD" : "STOCKING_LAYER", "I", null, layerRow(l.stockingLayerId(),
        amendment));
  }

  /** {@code results_stocking_layer(_amd).change}: the ten values, revision + 1, keyed by id and revision. */
  public void updateLayer(LayerRow l, boolean amendment, String user) {
    String table = amendment ? "STOCKING_LAYER_AMD" : "STOCKING_LAYER";
    Map<String, Object> before = layerRow(l.stockingLayerId(), amendment);
    StringBuilder set = new StringBuilder();
    for (int i = 0; i < LAYER_COLUMNS.size(); i++) set.append(LAYER_COLUMNS.get(i)).append(" = :c").append(i).append(", ");
    int n = jdbc.update("UPDATE the." + table.toLowerCase(java.util.Locale.ROOT) + " SET " + set
            + "update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE stocking_layer_id = :id AND revision_count = :rc",
        layerParams(l).addValue("user", user).addValue("rc", l.revisionCount()));
    requireOne(n, table);
    audit.record(table, "U", before, layerRow(l.stockingLayerId(), amendment));
  }

  private static MapSqlParameterSource layerParams(LayerRow l) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", l.stockingLayerId()).addValue("ssu", l.ssuId())
        .addValue("opening", l.openingId()).addValue("code", l.stockingLayerCode(), Types.VARCHAR);
    List<Object> v = l.values();
    for (int i = 0; i < v.size(); i++) {
      p.addValue("c" + i, v.get(i), i == 9 ? Types.VARCHAR : Types.NUMERIC);
    }
    return p;
  }

  /**
   * {@code delete_species(_amd)(layer, pref)}: the layer's species of that list whose code was not resubmitted
   * in it, by layer, code and revision (the "reorder" update after it matches nothing: legacy).
   */
  public void deleteSpeciesNotSubmitted(long layerId, String preferredInd, List<String> submittedCodes,
      boolean amendment) {
    String sfx = amendment ? "_amd" : "";
    String table = amendment ? "STOCKING_LAYER_SPECIES_AMD" : "STOCKING_LAYER_SPECIES";
    for (Map<String, Object> s : jdbc.queryForList("SELECT * FROM the.stocking_layer_species" + sfx
        + " WHERE stocking_layer_id = :layer AND preferred_ind = :pref",
        new MapSqlParameterSource("layer", layerId).addValue("pref", preferredInd))) {
      String code = (String) s.get("SILV_TREE_SPECIES_CODE");
      if (submittedCodes.contains(code)) continue;
      audit.record(table, "D", s, null);
      int n = jdbc.update("DELETE FROM the.stocking_layer_species" + sfx + " WHERE stocking_layer_id = :layer"
              + " AND silv_tree_species_code = :code AND revision_count = :rc",
          new MapSqlParameterSource("layer", layerId).addValue("code", code).addValue("rc", s.get("REVISION_COUNT")));
      requireOne(n, table);
    }
  }

  /**
   * {@code results_stocking_layer_species.add} with {@code species_order = order} (live) or
   * {@code results_stocking_layer_spp_amd.add}, which always takes {@code NVL(MAX(order),0)+1} of the list.
   */
  public void insertSpecies(SppRow s, long layerId, int order, boolean amendment, String user) {
    String sfx = amendment ? "_amd" : "";
    String orderSql = amendment
        ? "(SELECT NVL(MAX(species_order), 0) + 1 FROM the.stocking_layer_species_amd"
            + " WHERE stocking_layer_id = :layer AND preferred_ind = :pref)"
        : ":ord";
    jdbc.update("INSERT INTO the.stocking_layer_species" + sfx + " (stocking_layer_id, silv_tree_species_code,"
            + " min_height, species_order, preferred_ind, entry_timestamp, entry_userid, update_timestamp,"
            + " update_userid, revision_count) VALUES (:layer, :code, :height, " + orderSql + ", :pref, SYSDATE,"
            + " :user, SYSDATE, :user, :rc)",
        new MapSqlParameterSource("layer", layerId).addValue("code", s.speciesCode())
            .addValue("height", s.minHeight(), Types.NUMERIC).addValue("ord", order).addValue("pref", s.preferredInd())
            .addValue("user", user).addValue("rc", s.revisionCount()));
    audit.record(amendment ? "STOCKING_LAYER_SPECIES_AMD" : "STOCKING_LAYER_SPECIES", "I", null,
        speciesRow(layerId, s.speciesCode(), amendment));
  }

  /**
   * {@code change}: min height, list and (live only) species_order, revision + 1, keyed by layer, code and the
   * accumulated revision.
   */
  public void updateSpecies(SppRow s, long layerId, int order, boolean amendment, String user) {
    String table = amendment ? "STOCKING_LAYER_SPECIES_AMD" : "STOCKING_LAYER_SPECIES";
    Map<String, Object> before = speciesRow(layerId, s.speciesCode(), amendment);
    int n = jdbc.update("UPDATE the." + table.toLowerCase(java.util.Locale.ROOT) + " SET min_height = :height,"
            + " preferred_ind = :pref, " + (amendment ? "" : "species_order = :ord, ")
            + "update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE stocking_layer_id = :layer AND silv_tree_species_code = :code AND revision_count = :rc",
        new MapSqlParameterSource("layer", layerId).addValue("code", s.speciesCode())
            .addValue("height", s.minHeight(), Types.NUMERIC).addValue("pref", s.preferredInd())
            .addValue("ord", order).addValue("user", user).addValue("rc", s.revisionCount()));
    requireOne(n, table);
    audit.record(table, "U", before, speciesRow(layerId, s.speciesCode(), amendment));
  }

  /** {@code results_stocking_layer_spp_amd.remove_su} then {@code results_stocking_layer_amd.remove_su}. */
  public void removeAllLayers(long ssuId, boolean amendment) {
    String sfx = amendment ? "_amd" : "";
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssuId);
    for (Map<String, Object> s : jdbc.queryForList("SELECT * FROM the.stocking_layer_species" + sfx
        + " WHERE stocking_layer_id IN (SELECT stocking_layer_id FROM the.stocking_layer" + sfx
        + " WHERE stocking_standard_unit_id = :ssu) FOR UPDATE", p)) {
      audit.record(amendment ? "STOCKING_LAYER_SPECIES_AMD" : "STOCKING_LAYER_SPECIES", "D", s, null);
    }
    jdbc.update("DELETE FROM the.stocking_layer_species" + sfx + " WHERE stocking_layer_id IN (SELECT"
        + " stocking_layer_id FROM the.stocking_layer" + sfx + " WHERE stocking_standard_unit_id = :ssu)", p);
    for (Map<String, Object> l : jdbc.queryForList("SELECT * FROM the.stocking_layer" + sfx
        + " WHERE stocking_standard_unit_id = :ssu FOR UPDATE", p)) {
      audit.record(amendment ? "STOCKING_LAYER_AMD" : "STOCKING_LAYER", "D", l, null);
    }
    jdbc.update("DELETE FROM the.stocking_layer" + sfx + " WHERE stocking_standard_unit_id = :ssu", p);
  }

  /**
   * {@code results_standards.create_layer_spp_regime_amd}: a STOCKING_LAYER_AMD copy of each regime layer (by
   * layer id, {@code sl_seq}), then its species ordered by code ({@code species_order = NVL(MAX,0)+1}).
   */
  public void createAmdLayersForRegime(long openingId, long ssuId, long regimeId, String user) {
    List<Map<String, Object>> layers = jdbc.queryForList("SELECT srl.* FROM the.standards_regime sr,"
            + " the.standards_regime_layer srl WHERE sr.standards_regime_id = :id"
            + " AND srl.standards_regime_id = sr.standards_regime_id"
            + " ORDER BY srl.standards_regime_id, srl.standards_regime_layer_id",
        new MapSqlParameterSource("id", regimeId));
    for (Map<String, Object> rl : layers) {
      long layerId = nextLayerId();
      LayerRow l = new LayerRow(openingId, null, (String) rl.get("STOCKING_LAYER_CODE"), layerId, ssuId,
          dec(rl.get("TARGET_STOCKING")), dec(rl.get("RESIDUAL_BASAL_AREA")), dec(rl.get("MIN_HORIZONTAL_DISTANCE")),
          dec(rl.get("MIN_PREF_STOCKING_STANDARD")), dec(rl.get("MIN_POST_SPACING")),
          dec(rl.get("MIN_STOCKING_STANDARD")), dec(rl.get("MAX_POST_SPACING")), dec(rl.get("MAX_CONIFER")),
          dec(rl.get("HGHT_RELATIVE_TO_COMP")), (String) rl.get("TREE_SIZE_UNIT_CODE"), 1L);
      insertLayer(l, true, user);
      for (Map<String, Object> s : jdbc.queryForList("SELECT silv_tree_species_code, preferred_ind, min_height"
              + " FROM the.standards_regime_layer_species WHERE standards_regime_layer_id = :id"
              + " ORDER BY silv_tree_species_code",
          new MapSqlParameterSource("id", rl.get("STANDARDS_REGIME_LAYER_ID")))) {
        insertSpecies(new SppRow(openingId, null, l.stockingLayerCode(), (String) s.get("SILV_TREE_SPECIES_CODE"),
            layerId, ssuId, (String) s.get("PREFERRED_IND"), dec(s.get("MIN_HEIGHT")), 1L), layerId, 0, true, user);
      }
    }
  }

  /** {@code results_standards.create_layer_spp_no_regime_amd}: one empty 'I' layer. */
  public void createAmdLayerNoRegime(long openingId, long ssuId, String user) {
    insertLayer(new LayerRow(openingId, null, "I", nextLayerId(), ssuId, null, null, null, null, null, null, null,
        null, null, null, 1L), true, user);
  }

  /**
   * STOCKING_STANDARD_GEOMETRY / STOCKING_STANDARD_AMD_GEOMETRY upsert for the SU ({@code init}, then {@code add}
   * or {@code change} at the revision just read): the submitted geometry, its area (ha, 4 dp) and perimeter
   * (m, 4 dp) computed in Oracle, the SU feature class 2408 and the spatial metadata. The live table's audit
   * trigger ({@code RESULTS_SSG_AR_IUD_TRG}) is reproduced with {@link GeoAudit}; the AMD table has none.
   */
  public void upsertGeometry(SuRow su, boolean amendment, String user) {
    String table = amendment ? "the.stocking_standard_amd_geometry" : "the.stocking_standard_geometry";
    String geom = XmlGeometryValue.sql("wkt", "srid");
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", su.ssuId())
        .addValue("wkt", su.geometry().wkt()).addValue("srid", su.geometry().srid())
        .addValue("capture", su.captureMethodCode(), Types.VARCHAR).addValue("source", su.dataSourceCode(), Types.VARCHAR)
        .addValue("skey", FEATURE_CLASS_SKEY_SU).addValue("obs", sqlDate(su.observationDate()), Types.DATE)
        .addValue("comment", su.dataQualityComment(), Types.VARCHAR).addValue("user", user);
    List<Long> rev = jdbc.queryForList("SELECT revision_count FROM " + table + " WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", su.ssuId()), Long.class);
    if (rev.isEmpty() || rev.get(0) == null) {
      jdbc.update("INSERT INTO " + table + " (stocking_standard_unit_id, geometry, feature_area, feature_perimeter,"
          + " capture_method_code, data_source_code, feature_class_skey, observation_date, data_quality_comment,"
          + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
          + " SELECT :ssu, g.geom, ROUND(SDO_GEOM.SDO_AREA(g.geom, " + TOLERANCE + ") / 10000, 4),"
          + " ROUND(SDO_GEOM.SDO_LENGTH(g.geom, " + TOLERANCE + "), 4), :capture, :source, :skey, :obs, :comment,"
          + " :user, SYSDATE, :user, SYSDATE, 1 FROM (SELECT " + geom + " geom FROM dual) g", p);
      if (!amendment) geoAudit.inserted(GeoTable.STOCKING_STANDARD_GEOMETRY, su.ssuId());
      return;
    }
    Map<String, Object> before = amendment ? null : geoAudit.attributes(GeoTable.STOCKING_STANDARD_GEOMETRY,
        su.ssuId());
    boolean changed = !amendment && "Y".equals(jdbc.queryForObject("SELECT CASE WHEN x.geometry IS NULL"
        + " OR SDO_GEOM.RELATE(x.geometry, 'EQUAL', " + geom + ", " + TOLERANCE + ") = 'FALSE' THEN 'Y' ELSE 'N' END"
        + " FROM " + table + " x WHERE x.stocking_standard_unit_id = :ssu", p, String.class));
    int n = jdbc.update("UPDATE " + table + " x SET (geometry, feature_area, feature_perimeter) = (SELECT g.geom,"
        + " ROUND(SDO_GEOM.SDO_AREA(g.geom, " + TOLERANCE + ") / 10000, 4), ROUND(SDO_GEOM.SDO_LENGTH(g.geom, "
        + TOLERANCE + "), 4) FROM (SELECT " + geom + " geom FROM dual) g), capture_method_code = :capture,"
        + " data_source_code = :source, feature_class_skey = :skey, observation_date = :obs,"
        + " data_quality_comment = :comment, update_userid = :user, update_timestamp = SYSDATE,"
        + " revision_count = revision_count + 1 WHERE stocking_standard_unit_id = :ssu AND revision_count = :rc",
        p.addValue("rc", rev.get(0)));
    requireOne(n, amendment ? "STOCKING_STANDARD_AMD_GEOMETRY" : "STOCKING_STANDARD_GEOMETRY");
    if (!amendment) {
      geoAudit.updated(GeoTable.STOCKING_STANDARD_GEOMETRY, su.ssuId(), before,
          geoAudit.attributes(GeoTable.STOCKING_STANDARD_GEOMETRY, su.ssuId()), changed);
    }
  }

  /**
   * {@code RESULTS_MILESTONES.calculate_data} + {@code insert_milestone} (PROD:
   * {@code extent_feasible_declared_ind = NVL(NULL, 'N')}), audited as {@code RESULTS_SM_AR_IUD_TRG}.
   */
  public void insertMilestone(long openingId, long ssuId, String type, Integer early, Integer late, String user) {
    MilestoneDates.Due due = MilestoneDates.due(type, MilestoneDates.anchorDate(jdbc, openingId, type), early, late);
    MapSqlParameterSource k = new MapSqlParameterSource("ssu", ssuId).addValue("type", type);
    jdbc.update("INSERT INTO the.stocking_milestone (stocking_standard_unit_id, silv_milestone_type_code,"
            + " early_offset_years, late_offset_years, due_early_date, due_late_date, entry_timestamp, entry_userid,"
            + " revision_count, update_timestamp, update_userid, extent_feasible_declared_ind)"
            + " VALUES (:ssu, :type, :early, :late, :dueEarly, :dueLate, SYSDATE, :user, 1, SYSDATE, :user, 'N')",
        new MapSqlParameterSource("ssu", ssuId).addValue("type", type).addValue("early", early, Types.NUMERIC)
            .addValue("late", late, Types.NUMERIC).addValue("dueEarly", sqlDate(due.early()), Types.DATE)
            .addValue("dueLate", sqlDate(due.late()), Types.DATE).addValue("user", user));
    audit.record("STOCKING_MILESTONE", "I", null, row(MILESTONE_ROW, k));
  }

  // ══ process_milestone (§9 C.8b) ═════════════════════════════════════

  static final String MILESTONE_ROW = "SELECT * FROM the.stocking_milestone"
      + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type";

  /** {@code declared_date > SYSDATE} (evaluated by Oracle). */
  public boolean isFuture(LocalDate declaredDate) {
    return "Y".equals(jdbc.queryForObject("SELECT CASE WHEN :d > SYSDATE THEN 'Y' ELSE 'N' END FROM dual",
        new MapSqlParameterSource().addValue("d", sqlDate(declaredDate), Types.DATE), String.class));
  }

  /**
   * The PROD declaration UPDATE of {@code process_milestone} (PX:4042-4060): submission id, declared date,
   * declare_ind 'Y', declared user, revision + 1, extent_feasible_declared_ind as submitted (no NVL), the first
   * declaration's submitted date; keyed by SU and type with no revision check. Audited per row.
   *
   * @return the rows updated
   */
  public int declareMilestone(Long ssuId, String type, LocalDate declaredDate, String extentFeasibleDeclaredInd,
      long submissionId, String user) {
    MapSqlParameterSource k = new MapSqlParameterSource().addValue("ssu", ssuId, Types.NUMERIC).addValue("type", type);
    List<Map<String, Object>> before = jdbc.queryForList(MILESTONE_ROW + " FOR UPDATE", k);
    int n = jdbc.update("UPDATE the.stocking_milestone SET results_submission_id = :sub, declared_date = :d,"
            + " declare_ind = 'Y', declared_userid = :user, revision_count = revision_count + 1,"
            + " update_timestamp = SYSDATE, update_userid = :user, extent_feasible_declared_ind = :ext,"
            + " declaration_submitted_date = CASE WHEN declared_date IS NULL OR declaration_submitted_date IS NULL"
            + " THEN SYSDATE ELSE declaration_submitted_date END"
            + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type",
        new MapSqlParameterSource("sub", submissionId).addValue("d", sqlDate(declaredDate), Types.DATE)
            .addValue("user", user).addValue("ext", extentFeasibleDeclaredInd, Types.VARCHAR)
            .addValue("ssu", ssuId, Types.NUMERIC).addValue("type", type));
    for (Map<String, Object> b : before) audit.record("STOCKING_MILESTONE", "U", b, row(MILESTONE_ROW, k));
    return n;
  }

  /** {@code SELECT declare_ind INTO ...}: empty when the milestone row does not exist (NO_DATA_FOUND). */
  public Optional<String> milestoneDeclareInd(Long ssuId, String type) {
    if (ssuId == null) return Optional.empty();
    List<String> rows = jdbc.queryForList("SELECT declare_ind FROM the.stocking_milestone"
            + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type",
        new MapSqlParameterSource("ssu", ssuId).addValue("type", type), String.class);
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0) == null ? "" : rows.get(0));
  }

  /** {@code cur_fg}: the FG due early date, 0001-01-01 when NULL; null when the SU has no FG milestone. */
  public LocalDate fgDueEarly(Long ssuId) {
    if (ssuId == null) return null;
    List<Timestamp> rows = jdbc.queryForList("SELECT NVL(due_early_date, TO_DATE('0001-01-01', 'YYYY-MM-DD'))"
            + " FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = 'FG'",
        new MapSqlParameterSource("ssu", ssuId), Timestamp.class);
    return rows.isEmpty() ? null : localDate(rows.get(0));
  }

  /** Any FOREST_COVER of the opening ({@code chk_for_cov}). */
  public boolean hasForestCover(long openingId) {
    return count("SELECT COUNT(*) FROM the.forest_cover WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId)) > 0;
  }

  // ── helpers ──────────────────────────────────────────────────────────

  Map<String, Object> ssuRow(long ssuId, boolean amendment) {
    return row("SELECT * FROM the.stocking_standard_unit" + (amendment ? "_amd" : "")
        + " WHERE stocking_standard_unit_id = :ssu", new MapSqlParameterSource("ssu", ssuId));
  }

  Map<String, Object> ecologyRow(long ssuId, boolean amendment) {
    return row("SELECT * FROM the.stocking_ecology" + (amendment ? "_amd" : "")
        + " WHERE stocking_standard_unit_id = :ssu", new MapSqlParameterSource("ssu", ssuId));
  }

  Map<String, Object> layerRow(long layerId, boolean amendment) {
    return row("SELECT * FROM the.stocking_layer" + (amendment ? "_amd" : "") + " WHERE stocking_layer_id = :id",
        new MapSqlParameterSource("id", layerId));
  }

  Map<String, Object> speciesRow(long layerId, String code, boolean amendment) {
    return row("SELECT * FROM the.stocking_layer_species" + (amendment ? "_amd" : "")
            + " WHERE stocking_layer_id = :layer AND silv_tree_species_code = :code",
        new MapSqlParameterSource("layer", layerId).addValue("code", code));
  }

  private Map<String, Object> row(String sql, MapSqlParameterSource p) {
    List<Map<String, Object>> r = jdbc.queryForList(sql, p);
    return r.isEmpty() ? null : r.get(0);
  }

  private boolean activeCode(String table, String code) {
    if (code == null) return false;
    return count("SELECT COUNT(1) FROM the." + table + " WHERE " + table + " = :code"
        + " AND SYSDATE BETWEEN effective_date AND expiry_date", new MapSqlParameterSource("code", code)) > 0;
  }

  private long next(String sequence) {
    return jdbc.getJdbcTemplate().queryForObject("SELECT the." + sequence + ".NEXTVAL FROM dual", Long.class);
  }

  private int count(String sql, MapSqlParameterSource p) {
    Integer n = jdbc.queryForObject(sql, p, Integer.class);
    return n == null ? 0 : n;
  }

  private static void requireOne(int rows, String table) {
    if (rows != 1) throw new XmlStandardsModifiedException(table);
  }

  static Long longOrNull(Object o) {
    return o == null ? null : ((Number) o).longValue();
  }

  static Integer intOrNull(Object o) {
    return o == null ? null : ((Number) o).intValue();
  }

  static BigDecimal dec(Object o) {
    if (o == null) return null;
    if (o instanceof BigDecimal b) return b;
    return new BigDecimal(o.toString());
  }

  static LocalDate localDate(Timestamp t) {
    return t == null ? null : t.toLocalDateTime().toLocalDate();
  }

  static Date sqlDate(LocalDate d) {
    return d == null ? null : Date.valueOf(d);
  }
}
