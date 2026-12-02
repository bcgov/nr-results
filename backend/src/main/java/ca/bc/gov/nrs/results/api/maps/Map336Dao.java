package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The RESULTS336 polygon table ({@code RESULTS_336_FC_HIST_MAP.GET}, nr-mof-db
 * {@code V202610091457.25}, docs/legacy/plsql-catalog.md "RESULTS_336_FC_HIST_MAP.GET").
 *
 * <p>Legacy drove the table from the rendered image: only forest cover rows whose ESF submission
 * timestamp equalled the image's land status date were listed (online-saved forest cover never
 * appeared), from the current and the archive tables in two passes over a temp table. With live
 * maps there is no image, so the rows are those of the forest cover drawn: the current tables, or
 * the archive tables of the land status day (the RESULTS321 rule, {@code RESULTS_GET_FOREST_COVER_IND}).
 * The archive layers and species are joined on the archive date too (legacy joined the archive
 * tables on the forest cover id only, mixing archive dates). The break logic that blanks repeated
 * columns is {@link #blankRepeats}. SQL is unverified against Oracle.
 */
@Repository
public class Map336Dao {

  /** {@code RESULTS_GET_FOREST_COVER_IND(opening, day)}: 'H' archive row that day, else 'C' live row that day, else NULL. */
  static final String FOREST_COVER_IND_SQL = "SELECT CASE"
      + " WHEN EXISTS (SELECT 1 FROM the.forest_cover_archive a WHERE a.opening_id = :openingId"
      + " AND TRUNC(a.update_timestamp) = :day) THEN 'H'"
      + " WHEN EXISTS (SELECT 1 FROM the.forest_cover f WHERE f.opening_id = :openingId"
      + " AND TRUNC(f.update_timestamp) = :day) THEN 'C' END FROM dual";

  static final String ROWS_CURRENT_SQL = rowsSql(false);
  static final String ROWS_ARCHIVE_SQL = rowsSql(true);

  static String rowsSql(boolean archive) {
    String sameArchive = archive ? " AND fcl.archive_date = fc.archive_date" : "";
    String sameArchiveSpecies = archive ? " AND fcls.archive_date = fcl.archive_date" : "";
    return "SELECT ssu.standards_unit_id, fc.silv_polygon_no, fc.silv_polygon_area, fc.reference_year,"
        + " fc.site_index, fc.stocking_status_code, fc.stocking_type_code, fc.forest_cover_id,"
        + " fcl.forest_cover_layer_code, fcl.total_stems_per_ha, fcl.total_well_spaced_stems_per_ha,"
        + " fcl.well_spaced_stems_per_ha, fcl.free_growing_stems_per_ha, fcls.tree_species_code,"
        + " fcls.avg_age, fcls.avg_height, fcls.tree_species_pct"
        + " FROM the." + (archive ? "forest_cover_archive" : "forest_cover") + " fc"
        + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = fc.stocking_standard_unit_id"
        + " LEFT JOIN the." + (archive ? "forest_cover_layer_archive" : "forest_cover_layer") + " fcl"
        + " ON fcl.forest_cover_id = fc.forest_cover_id" + sameArchive
        + " LEFT JOIN the." + (archive ? "forest_cover_layer_species_arc" : "forest_cover_layer_species") + " fcls"
        + " ON fcls.forest_cover_id = fcl.forest_cover_id AND fcls.forest_cover_layer_id = fcl.forest_cover_layer_id"
        + sameArchiveSpecies
        + " WHERE fc.opening_id = :openingId"
        + (archive ? " AND fc.update_timestamp BETWEEN :dayStart AND :dayEnd" : "")
        // Legacy c_ssu order; the ids after it only make ties stable.
        + " ORDER BY fc.silv_polygon_no, fcl.forest_cover_layer_code, ssu.standards_unit_id,"
        + " fcls.tree_species_pct DESC, fc.forest_cover_id, fcl.forest_cover_layer_id, fcls.species_order";
  }

  private final NamedParameterJdbcTemplate jdbc;

  public Map336Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** {@code RESULTS_GET_FOREST_COVER_IND}; null when no forest cover was updated that day. */
  public String forestCoverInd(long openingId, LocalDate day) {
    return jdbc.queryForObject(FOREST_COVER_IND_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("day", Timestamp.valueOf(day.atStartOfDay())), String.class);
  }

  /** The table, blanked as legacy; {@code archiveDay} null = the current forest cover. */
  public List<Map336Row> rows(long openingId, LocalDate archiveDay) {
    MapSqlParameterSource p = new MapSqlParameterSource("openingId", openingId);
    if (archiveDay != null) {
      p.addValue("dayStart", Timestamp.valueOf(archiveDay.atStartOfDay()));
      p.addValue("dayEnd", Timestamp.valueOf(archiveDay.plusDays(1).atStartOfDay().minusSeconds(1)));
    }
    return blankRepeats(jdbc.query(archiveDay == null ? ROWS_CURRENT_SQL : ROWS_ARCHIVE_SQL, p, (rs, i) -> row(rs)));
  }

  static Map336Row row(ResultSet rs) throws SQLException {
    return new Map336Row(nz(rs.getString("standards_unit_id")), nz(rs.getString("silv_polygon_no")),
        num(rs, "silv_polygon_area"), num(rs, "reference_year"), num(rs, "site_index"),
        nz(rs.getString("stocking_status_code")), nz(rs.getString("stocking_type_code")),
        num(rs, "forest_cover_id"), nz(rs.getString("forest_cover_layer_code")), num(rs, "total_stems_per_ha"),
        num(rs, "total_well_spaced_stems_per_ha"), num(rs, "well_spaced_stems_per_ha"),
        num(rs, "free_growing_stems_per_ha"), nz(rs.getString("tree_species_code")), num(rs, "avg_age"),
        num(rs, "avg_height"), num(rs, "tree_species_pct"));
  }

  /**
   * The GET loop's break logic, in legacy order (each row compared with the previous one):
   * <ol>
   *   <li>SU changed ({@code NVL(prev_su,'!') <> NVL(su,'!')}; the first row too): every column;</li>
   *   <li>else polygon number changed: the SU is blank;</li>
   *   <li>else layer code changed: SU, polygon, area, ref year, site index, status and type are blank;</li>
   *   <li>else (a further species of the same layer): additionally the layer code and the four stems columns.</li>
   * </ol>
   * The comparisons use the unblanked values; "" stands for NULL as {@code NVL} did.
   */
  static List<Map336Row> blankRepeats(List<Map336Row> full) {
    List<Map336Row> out = new ArrayList<>(full.size());
    Map336Row prev = null;
    for (Map336Row r : full) {
      if (prev == null || !Objects.equals(prev.standardsUnitId(), r.standardsUnitId())) {
        out.add(r);
      } else if (!Objects.equals(prev.silvPolygonNo(), r.silvPolygonNo())) {
        out.add(new Map336Row("", r.silvPolygonNo(), r.silvPolygonArea(), r.referenceYear(), r.siteIndex(),
            r.stockingStatusCode(), r.stockingTypeCode(), r.forestCoverId(), r.forestCoverLayerCode(),
            r.totalStemsPerHa(), r.totalWellSpacedStemsPerHa(), r.wellSpacedStemsPerHa(), r.freeGrowingStemsPerHa(),
            r.treeSpeciesCode(), r.avgAge(), r.avgHeight(), r.treeSpeciesPct()));
      } else if (!Objects.equals(prev.forestCoverLayerCode(), r.forestCoverLayerCode())) {
        out.add(new Map336Row("", "", "", "", "", "", "", r.forestCoverId(), r.forestCoverLayerCode(),
            r.totalStemsPerHa(), r.totalWellSpacedStemsPerHa(), r.wellSpacedStemsPerHa(), r.freeGrowingStemsPerHa(),
            r.treeSpeciesCode(), r.avgAge(), r.avgHeight(), r.treeSpeciesPct()));
      } else {
        out.add(new Map336Row("", "", "", "", "", "", "", r.forestCoverId(), "", "", "", "", "",
            r.treeSpeciesCode(), r.avgAge(), r.avgHeight(), r.treeSpeciesPct()));
      }
      prev = r;
    }
    return out;
  }

  private static String num(ResultSet rs, String col) throws SQLException {
    String s = OracleText.number(rs.getBigDecimal(col));
    return s == null ? "" : s;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
