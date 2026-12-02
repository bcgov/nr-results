package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Damage;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Nma;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Species;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads of RESULTS328, straight from the THE tables (no PL/SQL): {@code ForestCoverStore.get} =
 * {@code RESULTS_321_OPEN_FOREST_COV.GET} current branch + {@code RESULTS_321_SUB_NON_MAPPED / SUB_LAYER /
 * SUB_SPECIES / SUB_DAMAGE_AGENT} GET, and {@code RESULTS_321_OPEN_FOREST_COV.GET_SU}
 * (docs/legacy/plsql-catalog.md "RESULTS_321_OPEN_FOREST_COV", "RESULTS_321_SUB_*"). Children are read per opening
 * rather than per polygon. SQL not yet verified against Oracle.
 */
@Repository
public class Fc328Dao {

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CANADA);
  private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd hh:mm:ss a", Locale.US);

  private final NamedParameterJdbcTemplate jdbc;

  public Fc328Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** One {@code GET_SU} row: value STOCKING_STANDARD_UNIT_ID, label STANDARDS_UNIT_ID. */
  public record SuOption(String stockingStandardUnitId, String standardsUnitId) {}

  /** {@code RESULTS_321_OPEN_FOREST_COV.GET_SU}. */
  public List<SuOption> suOptions(long openingId) {
    return jdbc.query("SELECT stocking_standard_unit_id, standards_unit_id FROM the.stocking_standard_unit"
            + " WHERE opening_id = :id ORDER BY standards_unit_id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new SuOption(text(rs.getBigDecimal(1)), nz(rs.getString(2))));
  }

  /** OPENING.OPEN_CATEGORY_CODE ("" when none). */
  public String openCategoryCode(long openingId) {
    List<String> rows = jdbc.queryForList("SELECT open_category_code FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), String.class);
    return rows.isEmpty() ? "" : nz(rows.get(0));
  }

  /**
   * {@code RESULTS_DIST_RECORD_COUNT(opening_id) > 0} (RESULTS_320 {@code P_DISTURBANCE_EXISTS_IND}): the opening has
   * an ACTIVITY_TREATMENT_UNIT with SILV_BASE_CODE 'DN'.
   */
  public boolean disturbanceExists(long openingId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.activity_treatment_unit"
            + " WHERE opening_id = :id AND silv_base_code = 'DN'",
        new MapSqlParameterSource("id", openingId), Integer.class);
    return n != null && n > 0;
  }

  /**
   * The opening's current forest cover ({@code ForestCoverStore.get} + {@code Package321Parser}), polygons in
   * {@code ORDER BY silv_polygon_no, stocking_standard_unit_id}, with their non-mapped areas and layer matrices.
   */
  public List<Polygon> forestCover(long openingId) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", openingId);
    Map<String, List<Nma>> nmas = new LinkedHashMap<>();
    jdbc.query("SELECT nma.forest_cover_id, nma.non_mapped_area_id, nma.non_mapped_area,"
        + " nma.stocking_status_code, nma.stocking_type_code"
        + " FROM the.forest_cover_non_mapped_area nma JOIN the.forest_cover fc ON fc.forest_cover_id = nma.forest_cover_id"
        + " WHERE fc.opening_id = :id ORDER BY nma.forest_cover_id, nma.non_mapped_area_id", p, rs -> {
          nmas.computeIfAbsent(text(rs.getBigDecimal(1)), k -> new ArrayList<>()).add(new Nma(nz(rs.getString(2)),
              text(rs.getBigDecimal(3)), nz(rs.getString(4)), nz(rs.getString(5))));
        });

    Map<String, List<Species>> species = new LinkedHashMap<>();
    jdbc.query("SELECT fcls.forest_cover_layer_id, fcls.species_order, fcls.tree_species_code,"
        + " fcls.tree_species_pct, fcls.avg_age, fcls.avg_height"
        + " FROM the.forest_cover_layer_species fcls"
        + " JOIN the.forest_cover_layer fcl ON fcl.forest_cover_id = fcls.forest_cover_id"
        + " AND fcl.forest_cover_layer_id = fcls.forest_cover_layer_id"
        + " JOIN the.tree_species_code tsc ON tsc.tree_species_code = fcls.tree_species_code"
        + " JOIN the.forest_cover fc ON fc.forest_cover_id = fcls.forest_cover_id"
        + " WHERE fc.opening_id = :id ORDER BY fcls.forest_cover_layer_id, fcls.species_order", p, rs -> {
          species.computeIfAbsent(text(rs.getBigDecimal(1)), k -> new ArrayList<>()).add(new Species(
              text(rs.getBigDecimal(2)), nz(rs.getString(3)), text(rs.getBigDecimal(4)), text(rs.getBigDecimal(5)),
              text(rs.getBigDecimal(6))));
        });

    Map<String, List<Damage>> damages = new LinkedHashMap<>();
    jdbc.query("SELECT fr.forest_cover_layer_id, fr.silv_damage_agent_code, fr.incidence_pct, fr.incidence_area"
        + " FROM the.forhealth_rslt fr"
        + " JOIN the.forest_cover_layer fcl ON fcl.forest_cover_id = fr.forest_cover_id"
        + " AND fcl.forest_cover_layer_id = fr.forest_cover_layer_id"
        + " JOIN the.silv_damage_agent_code sdac ON sdac.silv_damage_agent_code = fr.silv_damage_agent_code"
        + " JOIN the.forest_cover fc ON fc.forest_cover_id = fr.forest_cover_id"
        + " WHERE fc.opening_id = :id ORDER BY fr.forest_cover_layer_id, fr.silv_damage_agent_code", p, rs -> {
          damages.computeIfAbsent(text(rs.getBigDecimal(1)), k -> new ArrayList<>()).add(new Damage(
              nz(rs.getString(2)), text(rs.getBigDecimal(3)), text(rs.getBigDecimal(4))));
        });

    // RESULTS_321_SUB_LAYER: total stems is NULL for the silviculture layers (code LIKE '%S', CR731).
    Map<String, List<Fc328Layers.Loaded>> layers = new LinkedHashMap<>();
    jdbc.query("SELECT fcl.forest_cover_id, fcl.forest_cover_layer_id, fcl.forest_cover_layer_code,"
        + " fcl.crown_closure_pct, fcl.basal_area,"
        + " CASE WHEN fcl.forest_cover_layer_code LIKE '%S' THEN NULL ELSE fcl.total_stems_per_ha END AS total_stems,"
        + " fcl.total_well_spaced_stems_per_ha, fcl.well_spaced_stems_per_ha, fcl.free_growing_stems_per_ha"
        + " FROM the.forest_cover_layer fcl"
        + " JOIN the.forest_cover_layer_code flc ON flc.forest_cover_layer_code = fcl.forest_cover_layer_code"
        + " JOIN the.forest_cover fc ON fc.forest_cover_id = fcl.forest_cover_id"
        + " WHERE fc.opening_id = :id ORDER BY fcl.forest_cover_layer_id", p, rs -> {
          String layerId = text(rs.getBigDecimal(2));
          String code = nz(rs.getString(3));
          Stratum st = new Stratum(code, false, false, layerId, text(rs.getBigDecimal(4)), text(rs.getBigDecimal(5)),
              text(rs.getBigDecimal(6)), text(rs.getBigDecimal(7)), text(rs.getBigDecimal(8)),
              text(rs.getBigDecimal(9)), species.getOrDefault(layerId, List.of()),
              damages.getOrDefault(layerId, List.of()));
          layers.computeIfAbsent(text(rs.getBigDecimal(1)), k -> new ArrayList<>())
              .add(new Fc328Layers.Loaded(code, st));
        });

    return jdbc.query("SELECT fc.forest_cover_id, fc.silv_polygon_no, fc.silv_polygon_area, fc.silv_polygon_net_area,"
        + " fc.reference_year, fc.reentry_year, fc.site_index, fc.stocking_status_code, fc.stocking_type_code,"
        + " fc.silv_reserve_code, fc.silv_reserve_objective_code, fc.tree_cover_pattern_code, fc.site_class_code,"
        + " fc.tree_species_code, fc.site_index_source_code, fc.update_timestamp,"
        + " ssu.stocking_standard_unit_id, ssu.standards_unit_id,"
        // comment_ind: ANY comment linked to the opening (no type filter, unlike 320)
        + " CASE WHEN EXISTS (SELECT 1 FROM the.opening_comment_link ocl WHERE ocl.opening_id = fc.opening_id)"
        + " THEN 'Yes' ELSE 'No' END AS comment_ind"
        + " FROM the.forest_cover fc"
        + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = fc.stocking_standard_unit_id"
        + " WHERE fc.opening_id = :id ORDER BY fc.silv_polygon_no, ssu.stocking_standard_unit_id", p,
        (rs, i) -> polygon(rs, nmas, layers));
  }

  private static Polygon polygon(ResultSet rs, Map<String, List<Nma>> nmas,
      Map<String, List<Fc328Layers.Loaded>> layers) throws SQLException {
    String id = text(rs.getBigDecimal("forest_cover_id"));
    return new Polygon(id, false, truncTime(rs.getTimestamp("update_timestamp")),
        "Yes".equals(rs.getString("comment_ind")), text(rs.getBigDecimal("stocking_standard_unit_id")),
        nz(rs.getString("standards_unit_id")), nz(rs.getString("silv_polygon_no")),
        text(rs.getBigDecimal("silv_polygon_area")), text(rs.getBigDecimal("silv_polygon_net_area")),
        text(rs.getBigDecimal("reference_year")), nz(rs.getString("silv_reserve_code")),
        nz(rs.getString("silv_reserve_objective_code")), nz(rs.getString("site_class_code")),
        text(rs.getBigDecimal("site_index")), nz(rs.getString("site_index_source_code")),
        nz(rs.getString("stocking_status_code")), nz(rs.getString("stocking_type_code")),
        nz(rs.getString("tree_species_code")), nz(rs.getString("tree_cover_pattern_code")),
        text(rs.getBigDecimal("reentry_year")), false, nmas.getOrDefault(id, List.of()),
        Fc328Layers.fromDatabase(layers.getOrDefault(id, List.of())));
  }

  /** A NUMBER as the legacy adaptors' {@code getString}: plain, no trailing zeros, "" for NULL. */
  static String text(BigDecimal n) {
    if (n == null) return "";
    if (n.signum() == 0) return "0";
    return n.stripTrailingZeros().toPlainString();
  }

  static String nz(String s) {
    return s == null ? "" : s.trim();
  }

  /** {@code SIL_DATE_CONVERSION.convert_to_char_trunc_time}: 'YYYY-MM-DD', plus ' HH:MI:SS AM' when not midnight. */
  static String truncTime(Timestamp ts) {
    if (ts == null) return "";
    LocalDateTime t = ts.toLocalDateTime();
    return t.toLocalTime().toSecondOfDay() == 0 && t.getNano() == 0 ? DAY.format(t) : DAY_TIME.format(t);
  }
}
