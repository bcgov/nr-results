package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.jdbcText;
import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.nz;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_320_FOREST_COV_SUMM} local GET (nr-mof-db
 * {@code PACKAGE_BODIES/V202610091457.23__RESULTS_320_FOREST_COV_SUMM.sql}) and
 * {@code RESULTS_DIST_RECORD_COUNT} (non-XML mode). Read-only.
 */
@Repository
public class Fc320Dao {

  /** {@code Sil_Date_Conversion.CONVERT_TO_CHAR(MAX(update_timestamp), NULL, 'Y')}: YYYY-MM-DD. */
  static final String LAST_ACTION_SQL = "SELECT TO_CHAR(MAX(fc.update_timestamp), 'YYYY-MM-DD')"
      + " FROM the.forest_cover fc WHERE fc.opening_id = :openingId";

  /**
   * {@code p_stocking_comment}: the three-way join counts only when the opening has forest cover
   * AND a FORCOVER comment linked to the opening (kept as legacy: no forest cover gives "No").
   */
  static final String FORCOVER_COMMENT_SQL = "SELECT COUNT(*)"
      + " FROM the.opening_comment_link ocl, the.forest_cover fc, the.silviculture_comment sc"
      + " WHERE fc.opening_id = :openingId AND fc.opening_id = ocl.opening_id"
      + " AND ocl.silviculture_comment_id = sc.silviculture_comment_id"
      + " AND sc.silv_comment_type_code = 'FORCOVER'";

  /** {@code RESULTS_DIST_RECORD_COUNT(opening)} (p_xml_submission_ind FALSE): the opening's DN activities. */
  static final String DISTURBANCE_COUNT_SQL = "SELECT COUNT(1) FROM the.activity_treatment_unit atu"
      + " WHERE atu.opening_id = :openingId AND atu.silv_base_code = 'DN'";

  /**
   * The GET cursor: layer rows (FOREST_COVER outer-joined to its SU, layers and species 1/2/3) UNION
   * non-mapped rows, {@code ORDER BY 5, 7, 4} (polygon no, layer code, SU label; NULLs last). UNION
   * (not ALL) drops duplicate rows, as legacy.
   */
  static final String ROWS_SQL = "SELECT fc.forest_cover_id, fcl.forest_cover_layer_id,"
      + " ssu.standards_unit_id stocking_standard_unit_id, ssu.standards_unit_id ssu_sort, fc.silv_polygon_no,"
      + " TO_CHAR(NULL) non_mapped_area_id, fcl.forest_cover_layer_code layer_no, fc.silv_polygon_area,"
      + " fc.silv_polygon_net_area, fc.stocking_status_code stocking_status, fc.stocking_type_code stocking_type,"
      + " fc.reference_year,"
      // CR731: no Total Stems for silviculture layers
      + " CASE WHEN fcl.forest_cover_layer_code LIKE '%S' THEN NULL ELSE fcl.total_stems_per_ha END total_stems_per_ha,"
      + " fcl.well_spaced_stems_per_ha, fcl.total_well_spaced_stems_per_ha, fcl.free_growing_stems_per_ha,"
      + " fcls1.tree_species_code tree_species_1, fcls2.tree_species_code tree_species_2,"
      + " fcls3.tree_species_code tree_species_3"
      + " FROM the.forest_cover fc"
      + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = fc.stocking_standard_unit_id"
      + " LEFT JOIN the.forest_cover_layer fcl ON fcl.forest_cover_id = fc.forest_cover_id"
      + " LEFT JOIN the.forest_cover_layer_species fcls1 ON fcls1.forest_cover_id = fcl.forest_cover_id"
      + " AND fcls1.forest_cover_layer_id = fcl.forest_cover_layer_id AND fcls1.species_order = 1"
      + " LEFT JOIN the.forest_cover_layer_species fcls2 ON fcls2.forest_cover_id = fcl.forest_cover_id"
      + " AND fcls2.forest_cover_layer_id = fcl.forest_cover_layer_id AND fcls2.species_order = 2"
      + " LEFT JOIN the.forest_cover_layer_species fcls3 ON fcls3.forest_cover_id = fcl.forest_cover_id"
      + " AND fcls3.forest_cover_layer_id = fcl.forest_cover_layer_id AND fcls3.species_order = 3"
      + " WHERE fc.opening_id = :openingId"
      + " UNION"
      + " SELECT fc.forest_cover_id, TO_NUMBER(NULL) forest_cover_layer_id, TO_CHAR(NULL) stocking_standard_unit_id,"
      + " TO_CHAR(NULL) ssu_sort, fc.silv_polygon_no, fcn.non_mapped_area_id, TO_CHAR(NULL) layer_no,"
      + " fcn.non_mapped_area silv_polygon_area, TO_NUMBER(NULL) silv_polygon_net_area,"
      + " fcn.stocking_status_code stocking_status, fcn.stocking_type_code stocking_type,"
      + " TO_NUMBER(NULL) reference_year, TO_NUMBER(NULL) total_stems_per_ha, TO_NUMBER(NULL) well_spaced_stems_per_ha,"
      + " TO_NUMBER(NULL) total_well_spaced_stems_per_ha, TO_NUMBER(NULL) free_growing_stems_per_ha,"
      + " TO_CHAR(NULL) tree_species_1, TO_CHAR(NULL) tree_species_2, TO_CHAR(NULL) tree_species_3"
      + " FROM the.forest_cover fc, the.forest_cover_non_mapped_area fcn"
      + " WHERE fc.opening_id = :openingId AND fc.forest_cover_id = fcn.forest_cover_id"
      + " ORDER BY 5, 7, 4";

  private final NamedParameterJdbcTemplate jdbc;

  public Fc320Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static MapSqlParameterSource opening(long openingId) {
    return new MapSqlParameterSource("openingId", openingId);
  }

  public String lastActionDate(long openingId) {
    return jdbc.queryForObject(LAST_ACTION_SQL, opening(openingId), String.class);
  }

  public boolean forestCoverCommentExists(long openingId) {
    Long n = jdbc.queryForObject(FORCOVER_COMMENT_SQL, opening(openingId), Long.class);
    return n != null && n > 0;
  }

  public boolean disturbanceExists(long openingId) {
    Long n = jdbc.queryForObject(DISTURBANCE_COUNT_SQL, opening(openingId), Long.class);
    return n != null && n > 0;
  }

  public List<Fc320Row> rows(long openingId) {
    return jdbc.query(ROWS_SQL, opening(openingId), (rs, i) -> row(rs));
  }

  static Fc320Row row(ResultSet rs) throws SQLException {
    return new Fc320Row(rs.getLong("forest_cover_id"), jdbcText(rs.getBigDecimal("forest_cover_layer_id")),
        nz(rs.getString("stocking_standard_unit_id")), nz(rs.getString("silv_polygon_no")),
        nz(rs.getString("non_mapped_area_id")), nz(rs.getString("layer_no")),
        jdbcText(rs.getBigDecimal("silv_polygon_area")), jdbcText(rs.getBigDecimal("silv_polygon_net_area")),
        nz(rs.getString("stocking_status")), nz(rs.getString("stocking_type")),
        jdbcText(rs.getBigDecimal("reference_year")), nz(rs.getString("tree_species_1")),
        nz(rs.getString("tree_species_2")), nz(rs.getString("tree_species_3")),
        jdbcText(rs.getBigDecimal("total_stems_per_ha")), jdbcText(rs.getBigDecimal("total_well_spaced_stems_per_ha")),
        jdbcText(rs.getBigDecimal("well_spaced_stems_per_ha")), jdbcText(rs.getBigDecimal("free_growing_stems_per_ha")));
  }
}
