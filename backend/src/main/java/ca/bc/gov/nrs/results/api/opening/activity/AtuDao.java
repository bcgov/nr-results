package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Table-level SQL of {@code RESULTS_ATU} and the standalone functions it calls (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00850__RESULTS_ATU.sql}; {@code FUNCTIONS/V10.01457 RESULTS_GET_ACT_XREF_ID},
 * {@code V10.01459 RESULTS_GET_BASE_OBJ_COUNT}, {@code V10.01511 RESULTS_VALID_BASE_FUND},
 * {@code V10.01454 RESULTS_FOREST_COVER_EXIST_IND}, {@code V10.01452 RESULTS_DIST_RECORD_COUNT},
 * {@code V10.01463 RESULTS_GET_COMMENT}; {@code RESULTS_ACTIVITY.get_unit_of_measure};
 * {@code RESULTS_PLANTING_RSLT.get_actual_number_planted}). No business decisions here.
 *
 * <p>SELECT INTO statements that legacy did not guard (TOO_MANY_ROWS) throw
 * {@link IncorrectResultSizeDataAccessException}: a system error, as on the legacy screen.
 */
@Component
public class AtuDao {

  static final String TABLE = "the.activity_treatment_unit";
  static final String ROW = "SELECT * FROM the.activity_treatment_unit WHERE activity_treatment_unit_id = :id";
  static final String ROW_FOR_UPDATE = ROW + " FOR UPDATE";
  static final String ROWS_FOR_OPENING = "SELECT * FROM the.activity_treatment_unit WHERE opening_id = :id"
      + " ORDER BY activity_tu_seq_no, activity_treatment_unit_id";

  // RESULTS_GET_ACT_XREF_ID: technique/method NULL match only NULL.
  static final String ACT_XREF = "SELECT silv_activity_xref_id FROM the.silv_activity_xref WHERE silv_base_code = :base";
  static final String UOM =
      "SELECT silv_activity_measurement_code FROM the.silv_activity_xref WHERE silv_activity_xref_id = :id";
  static final String BASE_OBJ_COUNT = "SELECT COUNT(*) FROM the.silv_base_objective_xref"
      + " WHERE silv_base_code = :base AND silv_objective_code = :obj";
  static final String BASE_FUND = "SELECT 'X' FROM the.silv_base_funding_xref"
      + " WHERE silv_base_code = :base AND silv_fund_srce_code = :fund";
  // RESULTS_ATU.get_planned_treatment_cost (overload): first row, no ORDER BY.
  static final String UNIT_COST = "SELECT estimated_unit_cost FROM the.silv_activity_xref WHERE silv_base_code = :base"
      + " AND NVL(silv_technique_code, ' ') = NVL(:tech, ' ') AND NVL(silv_method_code, ' ') = NVL(:method, ' ')";

  static final String NEXT_ID = "SELECT the.atu_seq.NEXTVAL FROM dual";
  static final String NEXT_SEQ_NO =
      "SELECT NVL(MAX(activity_tu_seq_no), 0) + 1 FROM the.activity_treatment_unit WHERE opening_id = :id";

  static final String COUNT_PLANTING = "SELECT COUNT(1) FROM the.planting_rslt WHERE activity_treatment_unit_id = :id";
  static final String COUNT_ACTUAL_PLANTING = COUNT_PLANTING + " AND results_ind = 'Y'";
  static final String COUNT_RELIEF =
      "SELECT COUNT(1) FROM the.silv_relief_application WHERE activity_treatment_unit_id = :id";
  static final String COUNT_FOREST_COVER = "SELECT COUNT(1) FROM the.forest_cover WHERE opening_id = :id";
  static final String COUNT_ATUS = "SELECT COUNT(1) FROM the.activity_treatment_unit WHERE opening_id = :id";
  static final String COUNT_DISTURBANCES =
      "SELECT COUNT(1) FROM the.activity_treatment_unit WHERE opening_id = :id AND silv_base_code = 'DN'";
  static final String COUNT_COMMENTS = "SELECT COUNT(1) FROM the.silviculture_comment sc,"
      + " the.activity_treatment_unit atu, the.activity_tu_comment_link atcl"
      + " WHERE atu.activity_treatment_unit_id = :id"
      + " AND atu.activity_treatment_unit_id = atcl.activity_treatment_unit_id"
      + " AND atcl.silviculture_comment_id = sc.silviculture_comment_id";
  /**
   * The 316/317 map indicator. Legacy read {@code activity_tu_map_image.xml_render_complete_ind} (a pre-rendered image);
   * maps are now drawn live from the geometry (migration plan Q12), so the indicator is "the activity has geometry".
   */
  static final String MAP_RENDER_IND = "SELECT CASE WHEN EXISTS (SELECT 1 FROM the.activity_treatment_geometry"
      + " WHERE activity_treatment_unit_id = :id) THEN 'Y' ELSE 'N' END FROM dual";

  // post_save_processing: planned -> actual plant stock copy (V9.00850 2366-2404).
  static final String PLANTING_COPY = "INSERT INTO the.planting_rslt (activity_treatment_unit_id, results_ind,"
      + " plant_rslt_seq_no, silv_tree_species_code, number_planted, planted_no_beyond_xfer_limit,"
      + " climate_based_seed_xfer_ind, bid_price_per_tree, seedlot_number, veg_lot_id, request_skey, item_id,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT activity_treatment_unit_id, 'Y', plant_rslt_seq_no, silv_tree_species_code, number_planted,"
      + " planted_no_beyond_xfer_limit, climate_based_seed_xfer_ind, bid_price_per_tree, seedlot_number, veg_lot_id,"
      + " request_skey, item_id, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.planting_rslt WHERE activity_treatment_unit_id = :id AND results_ind = 'N'";
  static final String PLANTING_ACTUAL_ROWS = "SELECT * FROM the.planting_rslt"
      + " WHERE activity_treatment_unit_id = :id AND results_ind = 'Y' ORDER BY plant_rslt_seq_no";
  static final String ACTUAL_PLANTED =
      "SELECT SUM(number_planted) FROM the.planting_rslt WHERE activity_treatment_unit_id = :id AND results_ind = 'Y'";
  // No row-count check in legacy (V9.00850 2408-2414); the WHERE uses the revision just written.
  static final String UPDATE_ACT_PLANTED = "UPDATE the.activity_treatment_unit SET act_planted_no = :planted,"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE activity_treatment_unit_id = :id AND revision_count = :rc";

  // remove (V9.00850 2751-2803).
  static final String PLANTING_ROWS = "SELECT * FROM the.planting_rslt WHERE activity_treatment_unit_id = :id"
      + " ORDER BY results_ind, plant_rslt_seq_no";
  static final String DELETE_PLANTING = "DELETE FROM the.planting_rslt WHERE activity_treatment_unit_id = :id";
  static final String GEOMETRY_REVISION =
      "SELECT revision_count FROM the.activity_treatment_geometry WHERE activity_treatment_unit_id = :id";
  // results_activity_tu_geometry.remove (V9.00848): at the revision INIT read.
  static final String DELETE_GEOMETRY = "DELETE FROM the.activity_treatment_geometry"
      + " WHERE activity_treatment_unit_id = :id AND revision_count = :rc";
  static final String MAP_IMAGE_ROWS = "SELECT t.*, RAWTOHEX(t.activity_tu_map_image_guid) object_key"
      + " FROM the.activity_tu_map_image t WHERE t.activity_treatment_unit_id = :id";
  static final String DELETE_MAP_IMAGE =
      "DELETE FROM the.activity_tu_map_image WHERE activity_treatment_unit_id = :id";
  // RESULTS_SILVICULTURE_COMMENT.remove_all(atu): links first, so the comment delete matches nothing (R47, kept).
  static final String DELETE_COMMENT_LINKS =
      "DELETE FROM the.activity_tu_comment_link WHERE activity_treatment_unit_id = :id";
  static final String DELETE_LINKED_COMMENTS = "DELETE FROM the.silviculture_comment WHERE silviculture_comment_id IN"
      + " (SELECT silviculture_comment_id FROM the.activity_tu_comment_link WHERE activity_treatment_unit_id = :id)";

  private final NamedParameterJdbcTemplate jdbc;

  public AtuDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // ── rows ──────────────────────────────────────────────────────────────

  /** The full row, or null. */
  public Map<String, Object> row(long atuId) {
    List<Map<String, Object>> rows = jdbc.queryForList(ROW, id(atuId));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** {@code SELECT * ... FOR UPDATE}; a missing row is {@code record.modified2} (deleted meanwhile). */
  Map<String, Object> lockRow(long atuId) {
    List<Map<String, Object>> rows = jdbc.queryForList(ROW_FOR_UPDATE, id(atuId));
    if (rows.isEmpty()) throw new BusinessRuleException(RevisionCheck.modified2());
    return rows.get(0);
  }

  public List<Map<String, Object>> rowsForOpening(long openingId) {
    return jdbc.queryForList(ROWS_FOR_OPENING, id(openingId));
  }

  // ── code cross-references ─────────────────────────────────────────────

  /** {@code RESULTS_GET_ACT_XREF_ID(base, technique, method)}: NULL when not found; two rows raise. */
  public Long actXrefId(String base, String technique, String method) {
    MapSqlParameterSource p = new MapSqlParameterSource("base", base);
    StringBuilder sql = new StringBuilder(ACT_XREF);
    sql.append(technique == null ? " AND silv_technique_code IS NULL" : " AND silv_technique_code = :tech");
    sql.append(method == null ? " AND silv_method_code IS NULL" : " AND silv_method_code = :method");
    p.addValue("tech", technique).addValue("method", method);
    return single(jdbc.queryForList(sql.toString(), p, Long.class));
  }

  /** The two SQL texts {@link #actXrefId} runs (for tests). */
  static String actXrefSql(boolean techniqueNull, boolean methodNull) {
    return ACT_XREF + (techniqueNull ? " AND silv_technique_code IS NULL" : " AND silv_technique_code = :tech")
        + (methodNull ? " AND silv_method_code IS NULL" : " AND silv_method_code = :method");
  }

  /** {@code RESULTS_ACTIVITY.get_unit_of_measure}: the xref row's measurement code, NULL when none. */
  public String unitOfMeasure(String base, String technique, String method) {
    Long xref = actXrefId(base, technique, method);
    if (xref == null) return null;
    return first(jdbc.queryForList(UOM, id(xref), String.class));
  }

  /** {@code RESULTS_GET_BASE_OBJ_COUNT(base, objective)}. */
  public long baseObjectiveCount(String base, String objective) {
    return count(BASE_OBJ_COUNT, new MapSqlParameterSource("base", base).addValue("obj", objective));
  }

  /** {@code RESULTS_VALID_BASE_FUND(base, fund) IS NOT NULL}; two rows raise. */
  public boolean validBaseFund(String base, String fund) {
    return single(jdbc.queryForList(BASE_FUND, new MapSqlParameterSource("base", base).addValue("fund", fund),
        String.class)) != null;
  }

  /** The {@code estimated_unit_cost} of the first matching xref row (cursor FETCH), or null. */
  BigDecimal estimatedUnitCost(String base, String technique, String method) {
    return first(jdbc.queryForList(UNIT_COST, new MapSqlParameterSource("base", base).addValue("tech", technique)
        .addValue("method", method), BigDecimal.class));
  }

  // ── keys ──────────────────────────────────────────────────────────────

  long nextId() {
    return jdbc.queryForList(NEXT_ID, new MapSqlParameterSource(), Long.class).get(0);
  }

  /** {@code NVL(MAX(activity_tu_seq_no),0) + 1} for the opening (no lock, as legacy). */
  long nextSeqNo(Long openingId) {
    List<Long> v = jdbc.queryForList(NEXT_SEQ_NO, new MapSqlParameterSource("id", openingId), Long.class);
    return v.isEmpty() || v.get(0) == null ? 1L : v.get(0);
  }

  // ── writes ────────────────────────────────────────────────────────────

  /** The INSERT of {@code RESULTS_ATU.add} (every column; audit columns from {@code user}, SYSDATE). */
  static final String INSERT = "INSERT INTO the.activity_treatment_unit (activity_treatment_unit_id, activity_tu_seq_no, "
      + Stream.of(AtuColumn.values()).map(AtuColumn::sqlName).collect(Collectors.joining(", "))
      + ", entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:id, :seq, "
      + Stream.of(AtuColumn.values()).map(c -> ":" + c.sqlName()).collect(Collectors.joining(", "))
      + ", :user, SYSDATE, :user, SYSDATE, :rc)";

  void insert(long id, long seqNo, AtuDraft d, long revisionCount, UserContext user) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", id).addValue("seq", seqNo)
        .addValue("user", user.userId()).addValue("rc", revisionCount);
    for (AtuColumn c : AtuColumn.values()) p.addValue(c.sqlName(), bind(d.value(c)));
    jdbc.update(INSERT, p);
  }

  /** {@code SQL%ROWCOUNT} ignored, as legacy. */
  void updateActPlantedNo(long atuId, BigDecimal planted, long revisionCount, UserContext user) {
    jdbc.update(UPDATE_ACT_PLANTED, new MapSqlParameterSource("planted", planted).addValue("user", user.userId())
        .addValue("id", atuId).addValue("rc", revisionCount));
  }

  /** The planned plant stock copied as actual; returns the inserted rows. */
  List<Map<String, Object>> copyPlannedPlantingToActual(long atuId) {
    jdbc.update(PLANTING_COPY, id(atuId));
    return jdbc.queryForList(PLANTING_ACTUAL_ROWS, id(atuId));
  }

  List<Map<String, Object>> plantingRows(long atuId) {
    return jdbc.queryForList(PLANTING_ROWS, id(atuId));
  }

  void deletePlanting(long atuId) {
    jdbc.update(DELETE_PLANTING, id(atuId));
  }

  List<Map<String, Object>> mapImageRows(long atuId) {
    return jdbc.queryForList(MAP_IMAGE_ROWS, id(atuId));
  }

  void deleteMapImage(long atuId) {
    jdbc.update(DELETE_MAP_IMAGE, id(atuId));
  }

  void removeAllComments(long atuId) {
    jdbc.update(DELETE_COMMENT_LINKS, id(atuId));
    jdbc.update(DELETE_LINKED_COMMENTS, id(atuId));
  }

  // ── counts / indicators ───────────────────────────────────────────────

  long plantingCount(long atuId) {
    return count(COUNT_PLANTING, id(atuId));
  }

  long actualPlantingCount(long atuId) {
    return count(COUNT_ACTUAL_PLANTING, id(atuId));
  }

  long reliefApplicationCount(long atuId) {
    return count(COUNT_RELIEF, id(atuId));
  }

  /** {@code activity_count}: all ATUs of the opening, any base. */
  long atuCount(long openingId) {
    return count(COUNT_ATUS, id(openingId));
  }

  /** {@code RESULTS_FOREST_COVER_EXIST_IND(opening, 'N') = 'Y'}; a NULL opening gives false. */
  public boolean forestCoverExists(Long openingId) {
    return openingId != null && count(COUNT_FOREST_COVER, id(openingId)) > 0;
  }

  /** {@code RESULTS_DIST_RECORD_COUNT(opening)} online; NULL for a NULL opening. */
  public Long disturbanceCount(Long openingId) {
    return openingId == null ? null : count(COUNT_DISTURBANCES, id(openingId));
  }

  /** {@code RESULTS_GET_COMMENT(atu, NULL) = 'Y'}. */
  public boolean hasComments(long atuId) {
    return count(COUNT_COMMENTS, id(atuId)) > 0;
  }

  /** {@code results_activity_tu_geometry.init(id)}: the geometry row's revision, or null when none. */
  public Long geometryRevision(long atuId) {
    return first(jdbc.queryForList(GEOMETRY_REVISION, id(atuId), Long.class));
  }

  /** {@code results_activity_tu_geometry.remove}: the rows deleted (1 expected). */
  public int deleteGeometry(long atuId, long revisionCount) {
    return jdbc.update(DELETE_GEOMETRY, id(atuId).addValue("rc", revisionCount));
  }

  /** 316/317 map indicator: 'Y' when the activity has geometry (legacy: the rendered image flag; Q12). */
  public String mapRenderInd(long atuId) {
    String v = first(jdbc.queryForList(MAP_RENDER_IND, id(atuId), String.class));
    return v == null ? "N" : v;
  }

  /** {@code RESULTS_PLANTING_RSLT.get_actual_number_planted}: SUM of actual stock, NULL without rows. */
  public BigDecimal actualNumberPlanted(long atuId) {
    return first(jdbc.queryForList(ACTUAL_PLANTED, id(atuId), BigDecimal.class));
  }

  // ── helpers ───────────────────────────────────────────────────────────

  private long count(String sql, MapSqlParameterSource p) {
    List<Long> v = jdbc.queryForList(sql, p, Long.class);
    return v.isEmpty() || v.get(0) == null ? 0 : v.get(0);
  }

  private static MapSqlParameterSource id(long id) {
    return new MapSqlParameterSource("id", id);
  }

  static Object bind(Object v) {
    return v instanceof LocalDate d ? Date.valueOf(d) : v;
  }

  private static <T> T first(List<T> l) {
    return l == null || l.isEmpty() ? null : l.get(0);
  }

  /** SELECT INTO: NULL for no row (NO_DATA_FOUND handled), more than one raises (TOO_MANY_ROWS unhandled). */
  private static <T> T single(List<T> l) {
    if (l == null || l.isEmpty()) return null;
    if (l.size() > 1) throw new IncorrectResultSizeDataAccessException(1, l.size());
    return l.get(0);
  }
}
