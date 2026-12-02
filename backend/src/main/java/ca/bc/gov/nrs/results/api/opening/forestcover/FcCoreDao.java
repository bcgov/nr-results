package ca.bc.gov.nrs.results.api.opening.forestcover;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads of the forest cover core: the lookups of {@code RESULTS_FOR_COVER_VALIDATION} ({@link FcLookups}) and of the
 * accumulate procedures ({@code RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON}, {@code RESULTS_XML_SUBMISSION.
 * ACCUMULATE_*}). SQL unverified against Oracle (no database in this phase).
 */
@Repository
public class FcCoreDao implements FcLookups {

  /** {@code MOF_SPATIAL_VALIDATION.C_BCALBERS_SDO_TOLERANCE}. */
  static final String TOLERANCE = "0.0005";

  /** {@code ROUND(results_spatial_util.get_feature_area(g, 1))}: hectares to 1 decimal (the 4-decimal area first). */
  static String area1(String geometry) {
    return "ROUND(ROUND(SDO_GEOM.SDO_AREA(" + geometry + ", " + TOLERANCE + ") / 10000, 4), 1)";
  }

  static final String LOCK_OPENING = "SELECT opening_id FROM the.opening WHERE opening_id = :opening FOR UPDATE";
  static final String CURRENT_IDS =
      "SELECT forest_cover_id FROM the.forest_cover WHERE opening_id = :opening ORDER BY forest_cover_id";
  /** 321 ACCUMULATE_POLYGON: the stored geometry of the original polygon. */
  static final String ORIGINAL_GEOMETRY = "SELECT " + area1("g.geometry") + " area"
      + " FROM the.forest_cover_geometry g WHERE g.forest_cover_id = :fc";
  /** {@code RESULTS_WOODLOT_EXHIBIT_A.GET_CUT_BLOCK_GEOMETRY}. */
  static final String EXHIBIT_A_GEOMETRY = "SELECT " + area1("cbg.geometry") + " area"
      + " FROM the.cut_block_geom cbg, the.cut_block_open_admin cboa"
      + " WHERE cbg.cb_skey = cboa.cb_skey AND cboa.opening_prime_licence_ind = 'Y'"
      + " AND cboa.opening_id = :opening AND cbg.geometry IS NOT NULL";
  /** ACCUMULATE_POLYGON spatial-only key lookup (exact polygon number). */
  static final String EXISTING_ID = "SELECT forest_cover_id FROM the.forest_cover"
      + " WHERE opening_id = :opening AND silv_polygon_no = :poly";
  static final String SSU_IDS = "SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
      + " WHERE opening_id = :opening AND standards_unit_id = :su";
  static final String FC_SEQ = "SELECT the.fc_seq.NEXTVAL FROM dual";
  static final String FCLR_SEQ = "SELECT the.fclr_seq.NEXTVAL FROM dual";
  static final String FR_SEQ = "SELECT the.fr_seq.NEXTVAL FROM dual";

  static final String CODE_EFFECTIVE = "SELECT COUNT(1) FROM the.%1$s WHERE %1$s = :code"
      + " AND effective_date <= SYSDATE AND expiry_date >= SYSDATE";
  static final String XREF = "SELECT COUNT(1) FROM the.stocking_status_type_xref"
      + " WHERE stocking_type_code = :type AND stocking_status_code = :status";
  static final String EXISTING_POLYGONS = "SELECT COUNT(1) FROM the.forest_cover"
      + " WHERE opening_id = :opening AND TRIM(silv_polygon_no) = TRIM(:poly)";
  static final String REFERENCE_YEARS = "SELECT reference_year FROM the.forest_cover"
      + " WHERE opening_id = :opening AND silv_polygon_no = :poly";
  static final String CATEGORY = "SELECT open_category_code FROM the.opening WHERE opening_id = :opening";
  static final String CATEGORY_PLAN = "SELECT COUNT(1) FROM the.open_category_site_plan_code"
      + " WHERE open_category_site_plan_code = :cat";
  static final String DN_COUNT = "SELECT COUNT(1) FROM the.activity_treatment_unit"
      + " WHERE opening_id = :opening AND silv_base_code = 'DN'";
  static final String SPATIAL_REQUIRED = "SELECT spatial_required_date FROM the.opening_spatial_requirement"
      + " WHERE open_category_code = :cat AND NVL(business_area_description, ' ') = NVL(:area, ' ')";
  static final String PRIME_GROSS_AREA = "SELECT opening_gross_area FROM the.cut_block_open_admin"
      + " WHERE opening_id = :opening AND opening_prime_licence_ind = 'Y'";
  static final String TODAY = "SELECT TRUNC(SYSDATE) FROM dual";

  private final NamedParameterJdbcTemplate jdbc;

  public FcCoreDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // ── accumulate ──────────────────────────────────────────────────────

  /** Locks the opening row for the save (serialises forest cover saves); false when the opening does not exist. */
  public boolean lockOpening(long openingId) {
    return !jdbc.queryForList(LOCK_OPENING, opening(openingId), Long.class).isEmpty();
  }

  /** The opening's current {@code FOREST_COVER_ID}s. */
  public List<Long> currentForestCoverIds(long openingId) {
    return jdbc.queryForList(CURRENT_IDS, opening(openingId), Long.class);
  }

  /** The stored geometry of a polygon: empty when it has none, else its {@code get_feature_area(g, 1)}. */
  public Optional<GeometryInfo> originalGeometry(long forestCoverId) {
    List<Map<String, Object>> rows = jdbc.queryForList(ORIGINAL_GEOMETRY,
        new MapSqlParameterSource("fc", forestCoverId));
    return rows.isEmpty() ? Optional.empty() : Optional.of(new GeometryInfo(decimal(rows.get(0).get("AREA"))));
  }

  /** The prime block's Exhibit A polygons (legacy expects exactly one). */
  public List<GeometryInfo> exhibitAGeometries(long openingId) {
    return jdbc.queryForList(EXHIBIT_A_GEOMETRY, opening(openingId)).stream()
        .map(r -> new GeometryInfo(decimal(r.get("AREA")))).toList();
  }

  /** The existing ids of a polygon number (spatial-only key lookup). */
  public List<Long> existingIds(long openingId, String polygonNo) {
    return jdbc.queryForList(EXISTING_ID, opening(openingId).addValue("poly", polygonNo), Long.class);
  }

  public long nextForestCoverId() {
    return next(FC_SEQ);
  }

  public long nextLayerId() {
    return next(FCLR_SEQ);
  }

  public long nextForhealthId() {
    return next(FR_SEQ);
  }

  /** A geometry's {@code get_feature_area(g, 1)} (NULL for an empty/invalid geometry). */
  public record GeometryInfo(BigDecimal area) {
  }

  // ── FcLookups ───────────────────────────────────────────────────────

  @Override
  public boolean codeEffective(CodeTable table, String code) {
    if (code == null) return false;
    return count(String.format(CODE_EFFECTIVE, table.name().toLowerCase()), new MapSqlParameterSource("code", code))
        > 0;
  }

  @Override
  public boolean statusTypeXref(String stockingStatusCode, String stockingTypeCode) {
    if (stockingStatusCode == null || stockingTypeCode == null) return false;
    return count(XREF, new MapSqlParameterSource("type", stockingTypeCode).addValue("status", stockingStatusCode)) > 0;
  }

  @Override
  public long existingPolygonCount(long openingId, String polygonNo) {
    if (polygonNo == null) return 0;
    return count(EXISTING_POLYGONS, opening(openingId).addValue("poly", polygonNo));
  }

  @Override
  public List<Integer> existingReferenceYears(long openingId, String polygonNo) {
    if (polygonNo == null) return List.of();
    return jdbc.queryForList(REFERENCE_YEARS, opening(openingId).addValue("poly", polygonNo), Integer.class);
  }

  @Override
  public Optional<String> openingCategory(long openingId) {
    List<Map<String, Object>> rows = jdbc.queryForList(CATEGORY, opening(openingId));
    if (rows.isEmpty()) return Optional.empty();
    // The opening exists; its category may be NULL (Optional.of(null) is not allowed: "" stands for NULL here).
    Object c = rows.get(0).get("OPEN_CATEGORY_CODE");
    return Optional.of(c == null ? "" : c.toString());
  }

  @Override
  public boolean isCategoryPlan(String openCategoryCode) {
    if (openCategoryCode == null || openCategoryCode.isEmpty()) return false;
    return count(CATEGORY_PLAN, new MapSqlParameterSource("cat", openCategoryCode)) > 0;
  }

  @Override
  public long disturbanceCount(long openingId) {
    return count(DN_COUNT, opening(openingId));
  }

  @Override
  public LocalDate spatialRequiredDate(String openCategoryCode, String businessAreaDescription) {
    if (openCategoryCode == null || openCategoryCode.isEmpty()) return null;
    List<Date> d = jdbc.queryForList(SPATIAL_REQUIRED, new MapSqlParameterSource("cat", openCategoryCode)
        .addValue("area", businessAreaDescription), Date.class);
    return d.isEmpty() || d.get(0) == null ? null : d.get(0).toLocalDate();
  }

  @Override
  public BigDecimal primeOpeningGrossArea(long openingId) {
    List<BigDecimal> a = jdbc.queryForList(PRIME_GROSS_AREA, opening(openingId), BigDecimal.class);
    return a.isEmpty() ? null : a.get(0);
  }

  @Override
  public List<Long> ssuIds(long openingId, String standardsUnitId) {
    if (standardsUnitId == null) return List.of();
    return jdbc.queryForList(SSU_IDS, opening(openingId).addValue("su", standardsUnitId), Long.class);
  }

  @Override
  public LocalDate today() {
    Date d = jdbc.getJdbcTemplate().queryForObject(TODAY, Date.class);
    return d == null ? LocalDate.now() : d.toLocalDate();
  }

  // ── helpers ─────────────────────────────────────────────────────────

  private long next(String sql) {
    Long v = jdbc.getJdbcTemplate().queryForObject(sql, Long.class);
    if (v == null) throw new IllegalStateException("Sequence returned no value: " + sql);
    return v;
  }

  private long count(String sql, MapSqlParameterSource p) {
    Long n = jdbc.queryForObject(sql, p, Long.class);
    return n == null ? 0 : n;
  }

  private static MapSqlParameterSource opening(long openingId) {
    return new MapSqlParameterSource("opening", openingId);
  }

  static BigDecimal decimal(Object o) {
    if (o == null) return null;
    if (o instanceof BigDecimal b) return b;
    return new BigDecimal(o.toString());
  }
}
