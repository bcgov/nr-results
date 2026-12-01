package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The header SELECT of {@code RESULTS_335_SPMAP.GET}, {@code RESULTS_337_ACTIVITY_MAP.GET},
 * {@code RESULTS_342_SP_FC_OVERLAY_MAP.GET} and {@code RESULTS_336_FC_HIST_MAP.GET} (nr-mof-db
 * {@code V202610091457.24/.27/.28/.25}), table-level, with the SIL lookup functions inlined.
 *
 * <p>Kept from legacy: the prime-licence CBOA row is an inner join (also on 337, where the
 * unguarded {@code cboa.opening_prime_licence_ind = 'Y'} turned the outer join into one); the
 * licence's clients are outer-joined with {@code (ffc IS NULL OR type = 'A')} in the WHERE, so a
 * licence whose clients are all of another type finds no header ("No records found."), and several
 * 'A' clients give TOO_MANY_ROWS.
 *
 * <p>Dropped: the outer join to the rendered-image row (OPENING_MAP_IMAGE / ACTIVITY_TU_MAP_IMAGE /
 * FOREST_COVER_MAP_IMAGE), which only supplied the image GUID and the render flag ("XML Load
 * Failed"); live maps have neither. With it goes legacy's TOO_MANY_ROWS when an opening had two
 * 'SP' image rows. SQL is unverified against Oracle.
 */
@Repository
public class MapGeoHeaderDao {

  private static final String COLUMNS = "SELECT ou.org_unit_code || ' - ' || ou.org_unit_name org_unit_name,"
      + " cboa.forest_file_id,"
      + " LPAD(o.mapsheet_grid, 3) || o.mapsheet_letter || ' ' || LPAD(o.mapsheet_square, 3, '0') || ' '"
      + " || CASE WHEN o.mapsheet_quad IS NULL THEN NULL ELSE o.mapsheet_quad || '.' || o.mapsheet_sub_quad END"
      + " || ' ' || o.opening_number opening_number,"
      + " o.opening_locn_name,"
      + " cboa.cutting_permit_id || CASE WHEN cboa.cutting_permit_id IS NULL THEN NULL ELSE '/' END"
      + " || cboa.timber_mark cp_tm,"
      + " o.opening_id, ffc.client_number, cboa.cut_block_id, cboa.opening_gross_area, ffc.client_locn_code,"
      + " res.submission_timestamp";

  private static final String JOINS = " JOIN the.cut_block_open_admin cboa ON cboa.opening_id = o.opening_id"
      + " AND cboa.opening_prime_licence_ind = 'Y'"
      + " LEFT JOIN the.forest_file_client ffc ON ffc.forest_file_id = cboa.forest_file_id"
      + " LEFT JOIN the.results_electronic_submission res ON res.results_submission_id = o.results_submission_id"
      + " LEFT JOIN the.org_unit ou ON ou.org_unit_no = o.geo_district_no";

  private static final String CLIENT_FILTER =
      " AND (ffc.forest_file_id IS NULL OR ffc.forest_file_client_type_code = 'A')";

  /** 335 / 336 / 342: the opening's header. */
  static final String OPENING_SQL = COLUMNS + ", NULL atu_completion_date, NULL activity_area"
      + " FROM the.opening o" + JOINS + " WHERE o.opening_id = :openingId" + CLIENT_FILTER;

  /** 337: the opening's header plus the ATU's completion date and treated area. */
  static final String ACTIVITY_SQL = COLUMNS + ", atu.atu_completion_date,"
      + " atu.treatment_amount || ' ' || CASE WHEN atu.treatment_amount IS NULL THEN NULL"
      + " ELSE atu.silv_activity_measurement_code END activity_area"
      + " FROM the.activity_treatment_unit atu JOIN the.opening o ON o.opening_id = atu.opening_id" + JOINS
      + " WHERE atu.activity_treatment_unit_id = :atuId AND o.opening_id = :openingId" + CLIENT_FILTER;

  /** {@code SIL_GET_CLIENT_ACRONYM}: the acronym when exactly one row exists, else the client number. */
  static final String ACRONYM_SQL = "SELECT client_acronym FROM the.client_acronym WHERE client_number = :cn";

  /**
   * The land status snapshot the 336 header shows (legacy: the one of the rendered image): the
   * latest on the given day, or the latest overall for the current forest cover. Area = the sum of
   * the ten area columns with plain {@code +} (NULL propagates), as legacy.
   */
  static final String LAND_STATUS_SQL = "SELECT ols.opening_land_status_date,"
      + " (ols.np_for_area + ols.np_nat_area + ols.np_unn_area + ols.nsr_npl_area + ols.nsr_pl_area"
      + " + ols.nsr_nat_area + ols.sr_art_area + ols.sr_nat_area + ols.mat_area + ols.nc_br_area) area"
      + " FROM the.opening_land_status ols WHERE ols.opening_id = :openingId";

  private final NamedParameterJdbcTemplate jdbc;
  private final ClientDao clients;

  public MapGeoHeaderDao(NamedParameterJdbcTemplate jdbc, ClientDao clients) {
    this.jdbc = jdbc;
    this.clients = clients;
  }

  /** The header rows (legacy SELECT ... INTO: the caller maps 0 / more than 1 to the package's errors). */
  public List<Row> opening(long openingId) {
    return jdbc.query(OPENING_SQL, new MapSqlParameterSource("openingId", openingId), (rs, i) -> row(rs));
  }

  public List<Row> activity(long openingId, long atuId) {
    return jdbc.query(ACTIVITY_SQL, new MapSqlParameterSource("openingId", openingId).addValue("atuId", atuId),
        (rs, i) -> row(rs));
  }

  /** {@code Sil_Get_Client_Acronym(client_number)}; "" for a NULL client. */
  public String clientAcronym(String clientNumber) {
    if (clientNumber == null || clientNumber.isEmpty()) return "";
    List<String> r = jdbc.queryForList(ACRONYM_SQL, new MapSqlParameterSource("cn", clientNumber), String.class);
    return acronymOrNumber(r, clientNumber);
  }

  /** SELECT ... INTO with WHEN OTHERS: exactly one row gives its acronym, anything else the number. */
  static String acronymOrNumber(List<String> rows, String clientNumber) {
    if (rows.size() != 1) return clientNumber;
    return rows.get(0) == null ? "" : rows.get(0);
  }

  /** The 336 land status snapshot; null when the opening has none (on that day). */
  public LandStatus landStatus(long openingId, LocalDate day) {
    MapSqlParameterSource p = new MapSqlParameterSource("openingId", openingId);
    String sql = LAND_STATUS_SQL;
    if (day != null) {
      sql += " AND ols.opening_land_status_date BETWEEN :dayStart AND :dayEnd";
      p.addValue("dayStart", Timestamp.valueOf(day.atStartOfDay()));
      p.addValue("dayEnd", Timestamp.valueOf(day.plusDays(1).atStartOfDay().minusSeconds(1)));
    }
    List<LandStatus> rows = jdbc.query(sql + " ORDER BY ols.opening_land_status_date DESC", p, (rs, i) -> {
      Timestamp ts = rs.getTimestamp("opening_land_status_date");
      return new LandStatus(ts == null ? null : ts.toLocalDateTime(), text(OracleText.number(rs.getBigDecimal("area"))));
    });
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** One header row and the licence's client number (for the 336 Operation acronym). */
  public record Row(MapGeoHeader header, String clientNumber) {}

  /** One OPENING_LAND_STATUS snapshot: its date and total area (text). */
  public record LandStatus(LocalDateTime date, String area) {}

  private Row row(ResultSet rs) throws SQLException {
    String clientNumber = rs.getString("client_number");
    String clientName = clientNumber == null ? null : clients.clientName(clientNumber);
    Timestamp submitted = rs.getTimestamp("submission_timestamp");
    Timestamp completed = rs.getTimestamp("atu_completion_date");
    return new Row(new MapGeoHeader(
        text(rs.getString("org_unit_name")),
        text(rs.getString("forest_file_id")),
        text(rs.getString("opening_number")),
        text(rs.getString("opening_locn_name")),
        text(rs.getString("cp_tm")),
        text(OracleText.number(rs.getBigDecimal("opening_id"))),
        text(clientName),
        text(rs.getString("cut_block_id")),
        text(OracleText.number(rs.getBigDecimal("opening_gross_area"))),
        text(rs.getString("client_locn_code")),
        // CONVERT_TO_CHAR(res.submission_timestamp, 'YYYY-MM-DD HH24:MI:SS')
        submitted == null ? "" : MapGeoFormats.dateTime(submitted.toLocalDateTime()),
        // CONVERT_TO_CHAR(atu.atu_completion_date, NULL) = YYYY-MM-DD
        completed == null ? "" : MapGeoFormats.day(completed.toLocalDateTime()),
        text(rs.getString("activity_area"))), clientNumber);
  }

  private static String text(String s) {
    return s == null ? "" : s;
  }
}
