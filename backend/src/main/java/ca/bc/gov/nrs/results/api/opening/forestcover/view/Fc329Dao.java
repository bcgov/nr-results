package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.jdbcText;
import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.nz;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_329_FOREST_COVER_HIST.GET} (nr-mof-db {@code V9.00820}), with
 * {@code RESULTS_GET_FOREST_COVER_IND} inlined as two EXISTS. Read-only.
 */
@Repository
public class Fc329Dao {

  /**
   * OPENING_LAND_STATUS outer-joined to its rendered map image on the exact land status date-time,
   * newest first. The sums use plain {@code +} (NULL propagates), as legacy.
   */
  static final String HISTORY_SQL = "SELECT ols.opening_land_status_date,"
      + " (ols.np_for_area + ols.np_nat_area + ols.np_unn_area) np,"
      + " (ols.nsr_npl_area + ols.nsr_pl_area + ols.nsr_nat_area) nsr,"
      + " (ols.sr_art_area + ols.sr_nat_area) imm,"
      + " (ols.mat_area + ols.nc_br_area) other,"
      + " (ols.np_for_area + ols.np_nat_area + ols.np_unn_area + ols.nsr_npl_area + ols.nsr_pl_area"
      + " + ols.nsr_nat_area + ols.sr_art_area + ols.sr_nat_area + ols.mat_area + ols.nc_br_area) total,"
      + " fcmi.forest_cover_map_image_id opening_map_image_id,"
      + " CASE WHEN fcmi.forest_cover_map_image_id IS NULL THEN 'N' ELSE 'Y' END map,"
      + " CASE WHEN EXISTS (SELECT 1 FROM the.forest_cover_archive a WHERE a.opening_id = ols.opening_id"
      + " AND TRUNC(a.update_timestamp) = TRUNC(ols.opening_land_status_date)) THEN 'H'"
      + " WHEN EXISTS (SELECT 1 FROM the.forest_cover f WHERE f.opening_id = ols.opening_id"
      + " AND TRUNC(f.update_timestamp) = TRUNC(ols.opening_land_status_date)) THEN 'C' END history"
      + " FROM the.opening_land_status ols"
      + " LEFT JOIN the.forest_cover_map_image fcmi ON fcmi.opening_id = ols.opening_id"
      + " AND fcmi.opening_land_status_date = ols.opening_land_status_date AND fcmi.xml_render_complete_ind = 'Y'"
      + " WHERE ols.opening_id = :openingId"
      + " ORDER BY ols.opening_land_status_date DESC";

  private final NamedParameterJdbcTemplate jdbc;

  public Fc329Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Fc329Row> history(long openingId) {
    return jdbc.query(HISTORY_SQL, new MapSqlParameterSource("openingId", openingId), (rs, i) -> row(rs));
  }

  static Fc329Row row(ResultSet rs) throws SQLException {
    java.sql.Timestamp ts = rs.getTimestamp("opening_land_status_date");
    LocalDateTime d = ts == null ? null : ts.toLocalDateTime();
    return new Fc329Row(nz(OracleText.dateTruncTime(d)), nz(OracleText.day(d)),
        jdbcText(rs.getBigDecimal("np")), jdbcText(rs.getBigDecimal("nsr")), jdbcText(rs.getBigDecimal("imm")),
        jdbcText(rs.getBigDecimal("other")), jdbcText(rs.getBigDecimal("total")),
        jdbcText(rs.getBigDecimal("opening_map_image_id")), nz(rs.getString("map")), nz(rs.getString("history")));
  }
}
