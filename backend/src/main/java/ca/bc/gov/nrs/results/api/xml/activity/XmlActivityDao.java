package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SpatialMeta;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The table reads and writes of the activity part of the XML upload that no shared port covers
 * ({@code RESULTS_XML_SUBMISSION.ACCUMULATE_DISTURBANCE / _SILVICULTURE}, {@code RESULTS_ACTIVITY_VALIDATION},
 * {@code RESULTS_ACTIVITY.edit_disturbance}, {@code RESULTS_FOR_COVER_VALIDATION.VALIDATE_MILESTONE},
 * {@code RESULTS_PROCESS_XML.PROCESS_DISTURBANCE} and {@code RESULTS_ACTIVITY_TU_GEOMETRY}). Geometry is built in the
 * database from WKT ({@link XmlGeometryValue#SQL}). SQL unverified against Oracle (no database in phase 9).
 */
@Component
public class XmlActivityDao {

  /** {@code MOF_SPATIAL_VALIDATION.C_BCALBERS_SDO_TOLERANCE}. */
  static final String TOLERANCE = "0.0005";
  /** {@code RESULTS_SPATIAL_UTIL.c_feature_class_skey_atu}. */
  static final long SKEY_ATU = 2411;
  static final String GEOM = XmlGeometryValue.sql("wkt", "srid");

  // ── accumulate ──
  static final String ATU_KEY = "SELECT activity_treatment_unit_id, revision_count, activity_licensee_id"
      + " FROM the.activity_treatment_unit";
  /** {@code activity_cur} (disturbance: base DN; silviculture: any base); raw compare; the loop kept the last row. */
  static final String BY_LICENSEE = ATU_KEY + " WHERE opening_id = :opening AND activity_licensee_id = :lic";
  /** {@code atuid_cur}: the id hidden in the licensee id, any base. */
  static final String BY_ID = ATU_KEY + " WHERE opening_id = :opening AND activity_treatment_unit_id = :id";
  /** ACCUMULATE_DISTURBANCE fallback (single-row SELECT INTO). */
  static final String DISTURBANCE_FALLBACK = ATU_KEY + " WHERE silv_base_code = 'DN' AND opening_id = :opening"
      + " AND atu_completion_date = :completion AND treatment_amount = :amount";
  /** ACCUMULATE_SILVICULTURE fallback (single-row SELECT INTO). */
  static final String SILVICULTURE_FALLBACK = ATU_KEY + " WHERE opening_id = :opening AND silv_base_code = :base"
      + " AND (silv_technique_code = NVL(:tech, ' ') OR silv_technique_code IS NULL)"
      + " AND (silv_method_code = NVL(:method, ' ') OR silv_method_code IS NULL)";
  static final String ATU_SEQ = "SELECT the.atu_seq.NEXTVAL FROM dual";
  /** {@code results_spatial_util.get_feature_area(geometry, 1)}: hectares, 4 then 1 decimals. */
  static final String FEATURE_AREA_1 = "SELECT ROUND(ROUND(SDO_GEOM.SDO_AREA(" + GEOM + ", " + TOLERANCE
      + ") / 10000, 4), 1) FROM dual";

  // ── RESULTS_ACTIVITY_VALIDATION / edit_disturbance ──
  /** {@code check_activity_exists} (disturbance). */
  static final String DISTURBANCE_EXISTS = "SELECT COUNT(1) FROM the.activity_treatment_unit a"
      + " WHERE a.opening_id = :opening AND a.silv_base_code = 'DN' AND (a.activity_licensee_id = :lic"
      + " OR (a.treatment_amount = :amount AND a.atu_completion_date = :completion))";
  /** {@code check_activity_exists} (silviculture). */
  static final String ACTIVITY_EXISTS = "SELECT COUNT(1) FROM the.activity_treatment_unit"
      + " WHERE opening_id = :opening AND (activity_licensee_id = :lic OR (silv_base_code = :base"
      + " AND (silv_technique_code = NVL(:tech, ' ') OR silv_technique_code IS NULL)"
      + " AND (silv_method_code = NVL(:method, ' ') OR silv_method_code IS NULL)))";
  static final String ATU_INFO = "SELECT silv_base_code, results_ind FROM the.activity_treatment_unit"
      + " WHERE activity_treatment_unit_id = :id";
  static final String DUP_CURRENT = "SELECT COUNT('X') FROM the.activity_treatment_unit"
      + " WHERE opening_id = :opening AND silv_base_code = :base";
  static final Set<String> CODE_TABLES = Set.of("silv_base_code", "silv_technique_code", "silv_method_code",
      "silv_objective_code", "silv_fund_srce_code", "silv_milestone_type_code");
  /** AV-11: plain {@code =} (a NULL technique never matches). */
  static final String XREF_COUNT = "SELECT COUNT('X') FROM the.silv_activity_xref WHERE silv_base_code = :base"
      + " AND silv_technique_code = :tech AND silv_method_code = :method";
  /** The cursors' {@code silv_activity_xref unit} outer join ({@code NVL(...,'~')} on technique and method). */
  static final String UNIT_OF_MEASURE = "SELECT silv_activity_measurement_code FROM the.silv_activity_xref"
      + " WHERE silv_base_code = :base AND NVL(silv_technique_code, '~') = NVL(:tech, '~')"
      + " AND NVL(silv_method_code, '~') = NVL(:method, '~')";
  static final String ATU_COUNT = "SELECT COUNT('X') FROM the.activity_treatment_unit WHERE opening_id = :opening";
  static final String LOT_EXISTS = "SELECT COUNT(*) FROM (SELECT 'X' FROM the.seedlot WHERE seedlot_number = :lot"
      + " UNION SELECT 'X' FROM the.veg_lot WHERE veg_lot_id = :lot)";
  static final String LOT_SPECIES = "SELECT COUNT(*) FROM (SELECT 'X' FROM the.seedlot"
      + " WHERE vegetation_code = :species AND seedlot_number = :lot UNION SELECT 'X' FROM the.veg_lot"
      + " WHERE vegetation_code = :species AND veg_lot_id = :lot)";
  static final String TREE_SPECIES = "SELECT COUNT('X') FROM the.silv_tree_species_code"
      + " WHERE silv_tree_species_code = :code";
  /** edit_disturbance {@code get_timber_cur}: by licence only, first row of the DISTINCT. */
  static final String TIMBER = "SELECT DISTINCT cboa.timber_mark, hva.forest_district, ou.org_unit_code"
      + " FROM the.cut_block_open_admin cboa, the.cut_block cb, the.harvesting_authority hva, the.org_unit ou"
      + " WHERE cboa.forest_file_id = :file AND cboa.cb_skey = cb.cb_skey AND cb.hva_skey = hva.hva_skey"
      + " AND hva.forest_district = ou.org_unit_no";
  /** edit_disturbance {@code c_multi}, the CBOA half. */
  static final String CBOA_TENURES = "SELECT DISTINCT forest_file_id, cutting_permit_id, cut_block_id"
      + " FROM the.cut_block_open_admin WHERE opening_id = :opening";
  static final String OPENING_EXISTS = "SELECT COUNT('X') FROM the.opening WHERE opening_id = :opening";
  /** ACCUMULATE_TENURE {@code timber_cur} (the loop kept the last row). */
  static final String TENURE_TIMBER_MARK = "SELECT DISTINCT timber_mark FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :file AND cut_block_id = :block AND cutting_permit_id = NVL(:cp, ' ')";
  /** {@code RESULTS_DIST_RECORD_COUNT(opening, TRUE)}, the table half. */
  static final String DN_IDS = "SELECT activity_treatment_unit_id FROM the.activity_treatment_unit"
      + " WHERE opening_id = :opening AND silv_base_code = 'DN'";

  // ── VALIDATE_MILESTONE ──
  static final String SSU_EXISTS = "SELECT COUNT(1) FROM the.stocking_standard_unit"
      + " WHERE standards_unit_id = :su AND opening_id = :opening";
  static final String DECLARED = "SELECT m.declared_date FROM the.stocking_standard_unit s,"
      + " the.stocking_milestone m WHERE s.opening_id = :opening AND s.standards_unit_id = :su"
      + " AND m.silv_milestone_type_code = :type AND s.stocking_standard_unit_id = m.stocking_standard_unit_id";
  /** {@code RESULTS_OPENING.is_site_plan}. */
  static final String SITE_PLAN = "SELECT COUNT(*) n, COUNT(standards_regime_id) r FROM the.stocking_standard_unit"
      + " WHERE opening_id = :opening";

  // ── PROCESS_DISTURBANCE ──
  static final String NEXT_SEQ_NO = "SELECT NVL(MAX(activity_tu_seq_no + 1), 1) FROM the.activity_treatment_unit"
      + " WHERE opening_id = :opening";
  static final String DN_MEASUREMENT = "SELECT DISTINCT silv_activity_measurement_code FROM the.silv_activity_xref"
      + " WHERE silv_base_code = 'DN' AND silv_technique_code = 'HV'";
  static final String ROW = "SELECT * FROM the.activity_treatment_unit WHERE activity_treatment_unit_id = :id";
  static final String INSERT_DISTURBANCE = "INSERT INTO the.activity_treatment_unit (activity_treatment_unit_id,"
      + " activity_licensee_id, activity_tu_seq_no, treatment_amount, opening_id, org_unit_no, planned_date,"
      + " atu_start_date, atu_completion_date, results_ind, silv_base_code, silv_system_code,"
      + " silv_activity_measurement_code, silv_technique_code, disturbance_code, disturbance_completed_ind,"
      + " silv_cut_phase_code, silv_system_variant_code, cut_block_open_admin_id, results_submission_id,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:id, :lic, :seq, NVL(:amount, 0), :opening, :org, :planned, :start, :completion, :ind, :base,"
      + " :system, :uom, :tech, :dcode, :completed, :phase, :variant, :cboa, :submission, :user, SYSDATE, :user,"
      + " SYSDATE, 1)";
  static final String UPDATE_DISTURBANCE = "UPDATE the.activity_treatment_unit"
      + " SET results_submission_id = NVL(:submission, results_submission_id),"
      + " silv_system_code = NVL(:system, silv_system_code),"
      + " atu_completion_date = NVL(:completion, atu_completion_date),"
      + " results_ind = NVL2(:completion, 'Y', results_ind),"
      + " activity_licensee_id = NVL(:lic, activity_licensee_id),"
      + " treatment_amount = NVL(:amount, treatment_amount),"
      + " atu_start_date = :start,"
      + " cut_block_open_admin_id = :cboa,"
      + " disturbance_code = NVL(:dcode, disturbance_code),"
      + " disturbance_completed_ind = NVL(:completed, disturbance_completed_ind),"
      + " silv_cut_phase_code = NVL(:phase, silv_cut_phase_code),"
      + " silv_system_variant_code = NVL(:variant, silv_system_variant_code),"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE activity_treatment_unit_id = :id AND revision_count = :rc";

  // ── RESULTS_ACTIVITY_TU_GEOMETRY ──
  static final String GEOMETRY_REVISION = "SELECT revision_count FROM the.activity_treatment_geometry"
      + " WHERE activity_treatment_unit_id = :id FOR UPDATE";
  static final String SUBMITTED = "(SELECT " + GEOM + " geometry FROM dual) g";
  static final String AREA = "ROUND(SDO_GEOM.SDO_AREA(g.geometry, " + TOLERANCE + ") / 10000, 4)";
  static final String PERIMETER = "ROUND(SDO_GEOM.SDO_LENGTH(g.geometry, " + TOLERANCE + "), 4)";
  static final String INSERT_GEOMETRY = "INSERT INTO the.activity_treatment_geometry (activity_treatment_unit_id,"
      + " geometry, feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey,"
      + " observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) SELECT :id, g.geometry, " + AREA + ", " + PERIMETER + ", :capture, :source, :skey,"
      + " :observed, :comment, :user, SYSDATE, :user, SYSDATE, 1 FROM " + SUBMITTED;
  /** The ATUG trigger's {@code (:NEW IS NOT NULL AND :OLD IS NULL) OR RELATE(old,'EQUAL',new) = 'FALSE'}. */
  static final String GEOMETRY_CHANGED = "SELECT CASE WHEN t.geometry IS NULL OR SDO_GEOM.RELATE(t.geometry,"
      + " 'EQUAL', g.geometry, " + TOLERANCE + ") = 'FALSE' THEN 'Y' ELSE 'N' END"
      + " FROM the.activity_treatment_geometry t, " + SUBMITTED + " WHERE t.activity_treatment_unit_id = :id";
  static final String UPDATE_GEOMETRY = "UPDATE the.activity_treatment_geometry t SET (geometry, feature_area,"
      + " feature_perimeter) = (SELECT g.geometry, " + AREA + ", " + PERIMETER + " FROM " + SUBMITTED + "),"
      + " capture_method_code = :capture, data_source_code = :source, feature_class_skey = :skey,"
      + " observation_date = :observed, data_quality_comment = :comment, update_userid = :user,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE t.activity_treatment_unit_id = :id AND t.revision_count = :rc";

  /** An ATU key a lookup matched. */
  public record AtuKey(long id, Long revisionCount, String licenseeId) {}

  /** The existing ATU's base and indicator ({@code results_atu.get_silv_base_code / get_results_ind}). */
  public record AtuInfo(String silvBaseCode, String resultsInd) {}

  /** {@code get_timber_cur}'s first row. */
  public record Timber(String timberMark, Long forestDistrict, String orgUnitCode) {}

  private final NamedParameterJdbcTemplate jdbc;

  public XmlActivityDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // ── accumulate ──

  /** {@code activity_cur}: rows in id order (the loop kept the last). */
  public List<AtuKey> atusByLicensee(long openingId, String licenseeId, boolean disturbanceOnly) {
    if (licenseeId == null) return List.of();
    String sql = BY_LICENSEE + (disturbanceOnly ? " AND silv_base_code = 'DN'" : "")
        + " ORDER BY activity_treatment_unit_id";
    return keys(sql, opening(openingId).addValue("lic", licenseeId));
  }

  /** {@code atuid_cur}. */
  public List<AtuKey> atuInOpening(long openingId, BigDecimal id) {
    return keys(BY_ID, opening(openingId).addValue("id", id));
  }

  public List<AtuKey> disturbanceFallback(long openingId, LocalDate completion, BigDecimal amount) {
    if (completion == null || amount == null) return List.of();
    return keys(DISTURBANCE_FALLBACK, opening(openingId).addValue("completion", Date.valueOf(completion))
        .addValue("amount", amount));
  }

  public List<AtuKey> silvicultureFallback(long openingId, String base, String technique, String method) {
    if (base == null) return List.of();
    return keys(SILVICULTURE_FALLBACK, opening(openingId).addValue("base", base).addValue("tech", technique)
        .addValue("method", method));
  }

  public long nextAtuId() {
    return jdbc.getJdbcTemplate().queryForObject(ATU_SEQ, Long.class);
  }

  public BigDecimal featureArea1(XmlGeometryValue g) {
    return first(jdbc.queryForList(FEATURE_AREA_1, geometry(g), BigDecimal.class));
  }

  // ── validation ──

  public long disturbanceMatches(long openingId, String licenseeId, BigDecimal amount, LocalDate completion) {
    return count(DISTURBANCE_EXISTS, opening(openingId).addValue("lic", licenseeId).addValue("amount", amount)
        .addValue("completion", sqlDate(completion)));
  }

  public long activityMatches(long openingId, String licenseeId, String base, String technique, String method) {
    return count(ACTIVITY_EXISTS, opening(openingId).addValue("lic", licenseeId).addValue("base", base)
        .addValue("tech", technique).addValue("method", method));
  }

  public Optional<AtuInfo> atu(long atuId) {
    List<AtuInfo> v = jdbc.query(ATU_INFO, new MapSqlParameterSource("id", atuId),
        (rs, i) -> new AtuInfo(rs.getString(1), rs.getString(2)));
    return v.stream().findFirst();
  }

  /**
   * {@code is_dup_activity}'s count of current ATUs: technique, method, amount null-safe; a completion date also
   * needs {@code results_ind = :ind}.
   */
  public long currentDuplicates(long openingId, String base, String technique, String method, BigDecimal amount,
      LocalDate completion, String resultsInd) {
    if (base == null) return 0;
    String sql = DUP_CURRENT
        + (technique == null ? " AND silv_technique_code IS NULL" : " AND silv_technique_code = :tech")
        + (method == null ? " AND silv_method_code IS NULL" : " AND silv_method_code = :method")
        + (amount == null ? " AND treatment_amount IS NULL" : " AND treatment_amount = :amount")
        + (completion == null ? " AND atu_completion_date IS NULL"
            : " AND atu_completion_date = :completion AND results_ind = :ind");
    return count(sql, opening(openingId).addValue("base", base).addValue("tech", technique)
        .addValue("method", method).addValue("amount", amount).addValue("completion", sqlDate(completion))
        .addValue("ind", resultsInd));
  }

  /** {@code SELECT COUNT('X') FROM <table> WHERE <table> = :code AND effective_date <= SYSDATE AND expiry_date >= SYSDATE}. */
  public boolean codeEffective(String table, String code) {
    if (!CODE_TABLES.contains(table)) throw new IllegalArgumentException("Unknown code table " + table);
    if (code == null) return false;
    return count("SELECT COUNT('X') FROM the." + table + " WHERE " + table + " = :code"
        + " AND effective_date <= SYSDATE AND expiry_date >= SYSDATE", new MapSqlParameterSource("code", code)) > 0;
  }

  public long xrefCount(String base, String technique, String method) {
    if (base == null || technique == null || method == null) return 0;
    return count(XREF_COUNT, new MapSqlParameterSource("base", base).addValue("tech", technique)
        .addValue("method", method));
  }

  /** The measurement code of the outer-joined xref row (NULL when none). */
  public String unitOfMeasure(String base, String technique, String method) {
    if (base == null) return null;
    return first(jdbc.queryForList(UNIT_OF_MEASURE, new MapSqlParameterSource("base", base)
        .addValue("tech", technique).addValue("method", method), String.class));
  }

  public long atuCount(long openingId) {
    return count(ATU_COUNT, opening(openingId));
  }

  public boolean lotExists(String lot) {
    return count(LOT_EXISTS, new MapSqlParameterSource("lot", lot)) > 0;
  }

  public boolean lotSpeciesMatch(String species, String lot) {
    return count(LOT_SPECIES, new MapSqlParameterSource("lot", lot).addValue("species", species)) > 0;
  }

  public boolean treeSpeciesExists(String code) {
    return count(TREE_SPECIES, new MapSqlParameterSource("code", code)) > 0;
  }

  public Optional<Timber> timber(String forestFileId) {
    if (forestFileId == null) return Optional.empty();
    List<Timber> v = jdbc.query(TIMBER, new MapSqlParameterSource("file", forestFileId), (rs, i) -> {
      BigDecimal d = rs.getBigDecimal(2);
      return new Timber(rs.getString(1), d == null ? null : d.longValue(), rs.getString(3));
    });
    return v.stream().findFirst();
  }

  /** (file, cp, block) of the opening's CBOA rows. */
  public List<List<String>> cboaTenures(long openingId) {
    return jdbc.query(CBOA_TENURES, opening(openingId),
        (rs, i) -> java.util.Arrays.asList(rs.getString(1), rs.getString(2), rs.getString(3)));
  }

  public boolean openingExists(long openingId) {
    return count(OPENING_EXISTS, opening(openingId)) > 0;
  }

  /** ACCUMULATE_TENURE's timber mark (last row, upper case), NULL when none. */
  public String tenureTimberMark(String file, String block, String cp) {
    if (file == null || block == null) return null;
    List<String> v = jdbc.queryForList(TENURE_TIMBER_MARK, new MapSqlParameterSource("file", file)
        .addValue("block", block).addValue("cp", cp), String.class);
    String mark = v.isEmpty() ? null : v.get(v.size() - 1);
    return mark == null ? null : mark.toUpperCase(java.util.Locale.ROOT);
  }

  public List<Long> disturbanceIds(long openingId) {
    return jdbc.queryForList(DN_IDS, opening(openingId), Long.class);
  }

  // ── VALIDATE_MILESTONE ──

  public boolean ssuExists(long openingId, String standardsUnitId) {
    return count(SSU_EXISTS, opening(openingId).addValue("su", standardsUnitId)) > 0;
  }

  /** {@code declared_cur}: one entry per existing milestone row (NULL dates included). */
  public List<LocalDate> declaredDates(long openingId, String standardsUnitId, String milestoneType) {
    return jdbc.query(DECLARED, opening(openingId).addValue("su", standardsUnitId).addValue("type", milestoneType),
        (rs, i) -> {
          Date d = rs.getDate(1);
          return d == null ? null : d.toLocalDate();
        });
  }

  /** {@code RESULTS_OPENING.is_site_plan}: at least one SU and at least one with a regime. */
  public boolean isSitePlan(long openingId) {
    List<Map<String, Object>> v = jdbc.queryForList(SITE_PLAN, opening(openingId));
    if (v.isEmpty()) return false;
    return number(v.get(0).get("N")) > 0 && number(v.get(0).get("R")) > 0;
  }

  // ── PROCESS_DISTURBANCE ──

  public long nextSeqNo(long openingId) {
    Long v = first(jdbc.queryForList(NEXT_SEQ_NO, opening(openingId), Long.class));
    return v == null ? 1 : v;
  }

  /** The DISTINCT measurement codes (the caller needs exactly one, as SELECT INTO). */
  public List<String> disturbanceMeasurementCodes(String silvSystemCode) {
    String sql = DN_MEASUREMENT + (silvSystemCode == null ? " AND silv_method_code IS NULL"
        : " AND silv_method_code = :system");
    return jdbc.queryForList(sql, new MapSqlParameterSource("system", silvSystemCode), String.class);
  }

  public Map<String, Object> row(long atuId) {
    return first(jdbc.queryForList(ROW, new MapSqlParameterSource("id", atuId)));
  }

  public Map<String, Object> lockRow(long atuId) {
    return first(jdbc.queryForList(ROW + " FOR UPDATE", new MapSqlParameterSource("id", atuId)));
  }

  /** The disturbance INSERT of {@code process_disturbance} (direct SQL, not RESULTS_ATU). */
  public void insertDisturbance(SilvicRow r, long seqNo, BigDecimal grossArea, String resultsInd, LocalDate planned,
      LocalDate completion, String measurementCode, Long cboaId, String userId) {
    jdbc.update(INSERT_DISTURBANCE, new MapSqlParameterSource("id", r.activityTreatmentUnitId())
        .addValue("lic", r.activityLicenseeId()).addValue("seq", seqNo).addValue("amount", grossArea)
        .addValue("opening", r.openingId()).addValue("org", r.adminDistrictNo()).addValue("planned", sqlDate(planned))
        .addValue("start", sqlDate(r.atuStartDate())).addValue("completion", sqlDate(completion))
        .addValue("ind", resultsInd).addValue("base", r.silvBaseCode()).addValue("system", r.silvSystemCode())
        .addValue("uom", measurementCode).addValue("tech", r.silvTechniqueCode())
        .addValue("dcode", r.disturbanceCode()).addValue("completed", r.disturbanceCompletedInd())
        .addValue("phase", r.silvCutPhaseCode()).addValue("variant", r.silvSystemVariantCode())
        .addValue("cboa", cboaId).addValue("submission", r.resultsSubmissionId()).addValue("user", userId));
  }

  /** The disturbance UPDATE of {@code process_disturbance}; returns the row count. */
  public int updateDisturbance(SilvicRow r, BigDecimal grossArea, Long cboaId, Long revisionCount, String userId) {
    return jdbc.update(UPDATE_DISTURBANCE, new MapSqlParameterSource("id", r.activityTreatmentUnitId())
        .addValue("submission", r.resultsSubmissionId()).addValue("system", r.silvSystemCode())
        .addValue("completion", sqlDate(r.atuCompletionDate())).addValue("lic", r.activityLicenseeId())
        .addValue("amount", grossArea).addValue("start", sqlDate(r.atuStartDate())).addValue("cboa", cboaId)
        .addValue("dcode", r.disturbanceCode()).addValue("completed", r.disturbanceCompletedInd())
        .addValue("phase", r.silvCutPhaseCode()).addValue("variant", r.silvSystemVariantCode())
        .addValue("user", userId).addValue("rc", revisionCount));
  }

  // ── ACTIVITY_TREATMENT_GEOMETRY ──

  /** {@code results_activity_tu_geometry.init}: the row's revision (locked), NULL when there is none. */
  public Long geometryRevision(long atuId) {
    return first(jdbc.queryForList(GEOMETRY_REVISION, new MapSqlParameterSource("id", atuId), Long.class));
  }

  public void insertGeometry(long atuId, XmlGeometryValue g, SpatialMeta meta, String userId) {
    jdbc.update(INSERT_GEOMETRY, geometryParams(atuId, g, meta, userId));
  }

  public boolean geometryChanged(long atuId, XmlGeometryValue g) {
    return "Y".equals(first(jdbc.queryForList(GEOMETRY_CHANGED, geometry(g).addValue("id", atuId), String.class)));
  }

  public int updateGeometry(long atuId, XmlGeometryValue g, SpatialMeta meta, String userId, long revisionCount) {
    return jdbc.update(UPDATE_GEOMETRY, geometryParams(atuId, g, meta, userId).addValue("rc", revisionCount));
  }

  private static MapSqlParameterSource geometryParams(long atuId, XmlGeometryValue g, SpatialMeta meta,
      String userId) {
    return geometry(g).addValue("id", atuId).addValue("capture", meta.captureMethodCode())
        .addValue("source", meta.dataSourceCode()).addValue("skey", SKEY_ATU)
        .addValue("observed", sqlDate(meta.observationDate())).addValue("comment", meta.dataQualityComment())
        .addValue("user", userId);
  }

  // ── helpers ──

  private List<AtuKey> keys(String sql, MapSqlParameterSource p) {
    return jdbc.query(sql, p, (rs, i) -> {
      BigDecimal rc = rs.getBigDecimal(2);
      return new AtuKey(rs.getLong(1), rc == null ? null : rc.longValue(), rs.getString(3));
    });
  }

  static MapSqlParameterSource geometry(XmlGeometryValue g) {
    return new MapSqlParameterSource("wkt", g.wkt()).addValue("srid", g.srid());
  }

  private static MapSqlParameterSource opening(long openingId) {
    return new MapSqlParameterSource("opening", openingId);
  }

  static Date sqlDate(LocalDate d) {
    return d == null ? null : Date.valueOf(d);
  }

  private long count(String sql, MapSqlParameterSource p) {
    List<Long> v = jdbc.queryForList(sql, p, Long.class);
    return v.isEmpty() || v.get(0) == null ? 0 : v.get(0);
  }

  private static long number(Object o) {
    return o == null ? 0 : ((Number) o).longValue();
  }

  private static <T> T first(List<T> l) {
    return l == null || l.isEmpty() ? null : l.get(0);
  }
}
