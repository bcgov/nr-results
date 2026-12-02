package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.jdbcText;
import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.nz;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of the RESULTS321 reads: {@code RESULTS_321_OPEN_FOREST_COV.GET} (nr-mof-db
 * {@code V9.00814}), {@code RESULTS_321_SUB_NON_MAPPED / _SUB_LAYER / _SUB_SPECIES / _SUB_DAMAGE_AGENT}
 * ({@code V9.00815-00818}) and {@code RESULTS_GET_FOREST_COVER_IND} ({@code V10.01467}). Each read
 * has a current branch (live tables) and a historical branch (the archive tables, rows whose
 * original UPDATE_TIMESTAMP falls on the land status day).
 *
 * <p>Differences from legacy, all without effect on the rows shown:
 * <ul>
 *   <li>The polygon cursor's {@code GROUP BY} over every output column is a {@code SELECT DISTINCT};
 *       its {@code MAX(ocl.silviculture_comment_id)} outer join is an {@code EXISTS}.</li>
 *   <li>The historical polygon cursor listed FOREST_COVER_ARCHIVE_GEOMETRY with no join predicate
 *       (a Cartesian product the GROUP BY collapsed); it is dropped. Legacy returned no polygon
 *       at all if that table was empty.</li>
 *   <li>The sub reads took only the forest cover id; they are also held to the opening the
 *       tombstone allowed (EXISTS on the opening's forest cover row).</li>
 * </ul>
 */
@Repository
public class Fc321Dao {

  /** {@code RESULTS_GET_FOREST_COVER_IND(opening, day)}: 'H' archive row that day, else 'C' live row that day, else NULL. */
  static final String FOREST_COVER_IND_SQL = "SELECT CASE"
      + " WHEN EXISTS (SELECT 1 FROM the.forest_cover_archive a WHERE a.opening_id = :openingId"
      + " AND TRUNC(a.update_timestamp) = :day) THEN 'H'"
      + " WHEN EXISTS (SELECT 1 FROM the.forest_cover f WHERE f.opening_id = :openingId"
      + " AND TRUNC(f.update_timestamp) = :day) THEN 'C' END FROM dual";

  /** {@code fc.update_timestamp BETWEEN l_date AND l_date + 1 - 1/86400} (ptweb 45038). */
  static final String ON_DAY = " AND %s.update_timestamp BETWEEN :dayStart AND :dayEnd";

  static final String POLYGONS_CURRENT_SQL = polygonsSql(false);
  static final String POLYGONS_HISTORY_SQL = polygonsSql(true);
  static final String NON_MAPPED_CURRENT_SQL = "SELECT nm.non_mapped_area_id, nm.non_mapped_area,"
      + " nm.stocking_status_code, nm.stocking_type_code"
      + " FROM the.forest_cover_non_mapped_area nm"
      + " WHERE nm.forest_cover_id = :forestCoverId"
      + " AND EXISTS (SELECT 1 FROM the.forest_cover f WHERE f.forest_cover_id = nm.forest_cover_id"
      + " AND f.opening_id = :openingId)"
      + " ORDER BY nm.non_mapped_area_id";
  static final String NON_MAPPED_HISTORY_SQL = "SELECT nm.non_mapped_area_id, nm.non_mapped_area,"
      + " nm.stocking_status_code, nm.stocking_type_code"
      + " FROM the.forest_cover_archive fc, the.forest_cover_non_mapped_arc nm"
      + " WHERE fc.forest_cover_id = :forestCoverId AND nm.forest_cover_id = fc.forest_cover_id"
      + " AND fc.opening_id = :openingId" + String.format(ON_DAY, "fc")
      + " ORDER BY nm.non_mapped_area_id";
  static final String LAYERS_CURRENT_SQL = layersSql(false);
  static final String LAYERS_HISTORY_SQL = layersSql(true);
  static final String SPECIES_CURRENT_SQL = speciesSql(false);
  static final String SPECIES_HISTORY_SQL = speciesSql(true);
  static final String DAMAGE_CURRENT_SQL = damageSql(false);
  static final String DAMAGE_HISTORY_SQL = damageSql(true);

  private final NamedParameterJdbcTemplate jdbc;

  public Fc321Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** {@code code || ' - ' || description}, NULL when the code is NULL (legacy DECODE). */
  private static String described(String code, String desc) {
    return " CASE WHEN " + code + " IS NULL THEN NULL ELSE " + code + " || ' - ' || " + desc + " END";
  }

  /** The opening guard of a sub read: the forest cover row belongs to the opening. */
  private static String inOpening(String alias, boolean hist) {
    return " AND EXISTS (SELECT 1 FROM the." + (hist ? "forest_cover_archive" : "forest_cover")
        + " f WHERE f.forest_cover_id = " + alias + ".forest_cover_id AND f.opening_id = :openingId)";
  }

  static String polygonsSql(boolean hist) {
    return "SELECT DISTINCT"
        + " CASE WHEN EXISTS (SELECT 1 FROM the.opening_comment_link ocl WHERE ocl.opening_id = fc.opening_id)"
        + " THEN 'Yes' ELSE 'No' END comment_ind,"
        + " fc.update_timestamp, ssu.stocking_standard_unit_id, fc.forest_cover_id, fc.silv_polygon_no,"
        + " fc.silv_polygon_area, fc.silv_polygon_net_area, fc.reference_year, fc.reentry_year, fc.site_index,"
        + described("fc.stocking_status_code", "ssc.description") + " stocking_status,"
        + described("fc.stocking_type_code", "stc.description") + " stocking_type,"
        + described("fc.silv_reserve_code", "src.description") + " silv_reserve,"
        + described("fc.silv_reserve_objective_code", "sroc.description") + " silv_reserve_objective,"
        + described("fc.tree_cover_pattern_code", "tcpc.description") + " tree_cover_pattern,"
        + described("fc.site_class_code", "scc.description") + " site_class,"
        + described("fc.tree_species_code", "tsc.description") + " tree_species,"
        + described("fc.site_index_source_code", "sisc.description") + " site_index_source,"
        + " fc.stocking_status_code, fc.stocking_type_code, fc.silv_reserve_code, fc.silv_reserve_objective_code,"
        + " fc.tree_cover_pattern_code, fc.site_class_code, fc.tree_species_code, fc.site_index_source_code,"
        + " ssu.standards_unit_id"
        + " FROM the." + (hist ? "forest_cover_archive" : "forest_cover") + " fc"
        + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = fc.stocking_standard_unit_id"
        + " LEFT JOIN the.stocking_status_code ssc ON ssc.stocking_status_code = fc.stocking_status_code"
        + " LEFT JOIN the.stocking_type_code stc ON stc.stocking_type_code = fc.stocking_type_code"
        + " LEFT JOIN the.silv_reserve_code src ON src.silv_reserve_code = fc.silv_reserve_code"
        + " LEFT JOIN the.silv_reserve_objective_code sroc"
        + " ON sroc.silv_reserve_objective_code = fc.silv_reserve_objective_code"
        + " LEFT JOIN the.tree_cover_pattern_code tcpc ON tcpc.tree_cover_pattern_code = fc.tree_cover_pattern_code"
        + " LEFT JOIN the.site_class_code scc ON scc.site_class_code = fc.site_class_code"
        + " LEFT JOIN the.site_index_source_code sisc ON sisc.site_index_source_code = fc.site_index_source_code"
        + " LEFT JOIN the.tree_species_code tsc ON tsc.tree_species_code = fc.tree_species_code"
        + " WHERE fc.opening_id = :openingId"
        + (hist ? String.format(ON_DAY, "fc") : "")
        // Legacy ORDER BY silv_polygon_no, stocking_standard_unit_id; the id makes the pager stable.
        + " ORDER BY fc.silv_polygon_no, ssu.stocking_standard_unit_id, fc.forest_cover_id";
  }

  static String layersSql(boolean hist) {
    return "SELECT fcl.forest_cover_layer_id,"
        + described("fcl.forest_cover_layer_code", "fclc.description") + " layer_description,"
        + " fcl.forest_cover_layer_code forest_layer, fcl.basal_area, fcl.crown_closure_pct,"
        + " CASE WHEN fcl.forest_cover_layer_code LIKE '%S' THEN NULL ELSE fcl.total_stems_per_ha END total_stems_per_ha,"
        + " fcl.well_spaced_stems_per_ha, fcl.total_well_spaced_stems_per_ha, fcl.free_growing_stems_per_ha"
        + " FROM the." + (hist ? "forest_cover_layer_archive" : "forest_cover_layer") + " fcl"
        + " JOIN the.forest_cover_layer_code fclc ON fclc.forest_cover_layer_code = fcl.forest_cover_layer_code"
        + " WHERE fcl.forest_cover_id = :forestCoverId" + inOpening("fcl", hist)
        + (hist ? String.format(ON_DAY, "fcl") : "")
        + " ORDER BY fcl.forest_cover_layer_id";
  }

  static String speciesSql(boolean hist) {
    return "SELECT fcl.forest_cover_layer_code forest_layer, fcls.species_order,"
        + described("fcls.tree_species_code", "tsc.description") + " tree_species,"
        + " fcls.tree_species_pct, fcls.avg_age, fcls.avg_height"
        + " FROM the." + (hist ? "forest_cover_layer_archive" : "forest_cover_layer") + " fcl"
        + " JOIN the." + (hist ? "forest_cover_layer_species_arc" : "forest_cover_layer_species") + " fcls"
        + " ON fcls.forest_cover_id = fcl.forest_cover_id AND fcls.forest_cover_layer_id = fcl.forest_cover_layer_id"
        + " JOIN the.tree_species_code tsc ON tsc.tree_species_code = fcls.tree_species_code"
        + " WHERE fcl.forest_cover_id = :forestCoverId" + inOpening("fcl", hist)
        + (hist ? String.format(ON_DAY, "fcl") : "")
        + " ORDER BY fcls.forest_cover_layer_id, fcls.species_order";
  }

  static String damageSql(boolean hist) {
    return "SELECT fcl.forest_cover_layer_code forest_layer,"
        + described("fr.silv_damage_agent_code", "sdac.description") + " silv_damage_agent,"
        + " fr.incidence_pct, fr.incidence_area"
        + " FROM the." + (hist ? "forest_cover_layer_archive" : "forest_cover_layer") + " fcl"
        + " JOIN the." + (hist ? "forhealth_rslt_archive" : "forhealth_rslt") + " fr"
        + " ON fr.forest_cover_id = fcl.forest_cover_id AND fr.forest_cover_layer_id = fcl.forest_cover_layer_id"
        + " JOIN the.silv_damage_agent_code sdac ON sdac.silv_damage_agent_code = fr.silv_damage_agent_code"
        + " WHERE fcl.forest_cover_id = :forestCoverId" + inOpening("fcl", hist)
        + (hist ? String.format(ON_DAY, "fcl") : "")
        + " ORDER BY fr.forest_cover_layer_id, fr.silv_damage_agent_code";
  }

  /** {@code RESULTS_GET_FOREST_COVER_IND}; null when no forest cover was updated that day. */
  public String forestCoverInd(long openingId, LocalDate day) {
    return jdbc.queryForObject(FOREST_COVER_IND_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("day", Timestamp.valueOf(day.atStartOfDay())), String.class);
  }

  private static MapSqlParameterSource params(long openingId, Long forestCoverId, LocalDate day) {
    MapSqlParameterSource p = new MapSqlParameterSource("openingId", openingId);
    if (forestCoverId != null) p.addValue("forestCoverId", forestCoverId);
    if (day != null) {
      p.addValue("dayStart", Timestamp.valueOf(day.atStartOfDay()));
      p.addValue("dayEnd", Timestamp.valueOf(Fc321Formats.endOfDay(day)));
    }
    return p;
  }

  /** The polygon cursor; {@code day} null = current branch. */
  public List<Fc321Detail.Polygon> polygons(long openingId, LocalDate day) {
    return jdbc.query(day == null ? POLYGONS_CURRENT_SQL : POLYGONS_HISTORY_SQL, params(openingId, null, day),
        (rs, i) -> polygon(rs));
  }

  public List<Fc321Detail.NonMappedArea> nonMappedAreas(long openingId, long forestCoverId, LocalDate day) {
    return jdbc.query(day == null ? NON_MAPPED_CURRENT_SQL : NON_MAPPED_HISTORY_SQL,
        params(openingId, forestCoverId, day),
        (rs, i) -> new Fc321Detail.NonMappedArea(nz(rs.getString("non_mapped_area_id")),
            jdbcText(rs.getBigDecimal("non_mapped_area")), nz(rs.getString("stocking_status_code")),
            nz(rs.getString("stocking_type_code"))));
  }

  public List<Fc321Detail.LayerValues> layers(long openingId, long forestCoverId, LocalDate day) {
    return jdbc.query(day == null ? LAYERS_CURRENT_SQL : LAYERS_HISTORY_SQL, params(openingId, forestCoverId, day),
        (rs, i) -> new Fc321Detail.LayerValues(jdbcText(rs.getBigDecimal("forest_cover_layer_id")),
            nz(rs.getString("layer_description")), nz(rs.getString("forest_layer")),
            jdbcText(rs.getBigDecimal("basal_area")), jdbcText(rs.getBigDecimal("crown_closure_pct")),
            jdbcText(rs.getBigDecimal("total_stems_per_ha")), jdbcText(rs.getBigDecimal("well_spaced_stems_per_ha")),
            jdbcText(rs.getBigDecimal("total_well_spaced_stems_per_ha")),
            jdbcText(rs.getBigDecimal("free_growing_stems_per_ha"))));
  }

  public List<Fc321Detail.Species> species(long openingId, long forestCoverId, LocalDate day) {
    return jdbc.query(day == null ? SPECIES_CURRENT_SQL : SPECIES_HISTORY_SQL, params(openingId, forestCoverId, day),
        (rs, i) -> new Fc321Detail.Species(nz(rs.getString("forest_layer")),
            jdbcText(rs.getBigDecimal("species_order")), nz(rs.getString("tree_species")),
            jdbcText(rs.getBigDecimal("tree_species_pct")), jdbcText(rs.getBigDecimal("avg_age")),
            jdbcText(rs.getBigDecimal("avg_height"))));
  }

  public List<Fc321Detail.DamageAgent> damageAgents(long openingId, long forestCoverId, LocalDate day) {
    return jdbc.query(day == null ? DAMAGE_CURRENT_SQL : DAMAGE_HISTORY_SQL, params(openingId, forestCoverId, day),
        (rs, i) -> new Fc321Detail.DamageAgent(nz(rs.getString("forest_layer")),
            nz(rs.getString("silv_damage_agent")), jdbcText(rs.getBigDecimal("incidence_pct")),
            jdbcText(rs.getBigDecimal("incidence_area"))));
  }

  static Fc321Detail.Polygon polygon(ResultSet rs) throws SQLException {
    Timestamp ts = rs.getTimestamp("update_timestamp");
    return new Fc321Detail.Polygon(nz(rs.getString("comment_ind")),
        nz(ts == null ? null : OracleText.dateTruncTime(ts.toLocalDateTime())),
        jdbcText(rs.getBigDecimal("stocking_standard_unit_id")), rs.getLong("forest_cover_id"),
        nz(rs.getString("silv_polygon_no")), jdbcText(rs.getBigDecimal("silv_polygon_area")),
        jdbcText(rs.getBigDecimal("silv_polygon_net_area")), jdbcText(rs.getBigDecimal("reference_year")),
        jdbcText(rs.getBigDecimal("reentry_year")), jdbcText(rs.getBigDecimal("site_index")),
        nz(rs.getString("stocking_status")), nz(rs.getString("stocking_type")), nz(rs.getString("silv_reserve")),
        nz(rs.getString("silv_reserve_objective")), nz(rs.getString("tree_cover_pattern")),
        nz(rs.getString("site_class")), nz(rs.getString("tree_species")), nz(rs.getString("site_index_source")),
        nz(rs.getString("stocking_status_code")), nz(rs.getString("stocking_type_code")),
        nz(rs.getString("silv_reserve_code")), nz(rs.getString("silv_reserve_objective_code")),
        nz(rs.getString("tree_cover_pattern_code")), nz(rs.getString("site_class_code")),
        nz(rs.getString("tree_species_code")), nz(rs.getString("site_index_source_code")),
        nz(rs.getString("standards_unit_id")));
  }
}
