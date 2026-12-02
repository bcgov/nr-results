package ca.bc.gov.nrs.results.api.opening.landstatus;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_LAND_STATUS} and {@code RESULTS_330_LAND_STATUS}
 * (nr-mof-db {@code PACKAGE_BODIES/V9.00866__RESULTS_LAND_STATUS.sql},
 * {@code V9.00821__RESULTS_330_LAND_STATUS.sql}). "Today" is always the
 * database's {@code TRUNC(SYSDATE)}, never the JVM clock, as legacy.
 */
@Repository
public class LandStatusDao {

  /** The 11 area columns in the legacy UPDATE's SET order. */
  static final String AREA_SET = "np_unn_area = :npUnn, np_nat_area = :npNat, np_for_area = :npFor,"
      + " nsr_npl_area = :nsrNpl, nsr_nat_area = :nsrNat, nsr_pl_area = :nsrPl, sr_art_area = :srArt,"
      + " sr_nat_area = :srNat, nc_br_area = :ncBr, mat_area = :mat, fg_norm_area = :fgNorm";

  private final NamedParameterJdbcTemplate jdbc;

  public LandStatusDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static MapSqlParameterSource id(long openingId) {
    return new MapSqlParameterSource("openingId", openingId);
  }

  // ---- CALCULATE_LAND_STATUS inputs ----

  /** {@code forest_cover.silv_polygon_net_area} of the opening, summed per (status, type). */
  public List<StockingAreaSum> forestCoverSums(long openingId) {
    return jdbc.query(
        "SELECT fc.stocking_status_code, fc.stocking_type_code, SUM(fc.silv_polygon_net_area) area"
            + " FROM the.forest_cover fc WHERE fc.opening_id = :openingId"
            + " GROUP BY fc.stocking_status_code, fc.stocking_type_code",
        id(openingId),
        (rs, i) -> new StockingAreaSum(rs.getString(1), rs.getString(2), rs.getBigDecimal(3)));
  }

  /**
   * {@code forest_cover_non_mapped_area.non_mapped_area} of the opening's polygons,
   * summed per the non-mapped row's own (status, type).
   */
  public List<StockingAreaSum> nonMappedSums(long openingId) {
    return jdbc.query(
        "SELECT nmc.stocking_status_code, nmc.stocking_type_code, SUM(nmc.non_mapped_area) area"
            + " FROM the.forest_cover fc, the.forest_cover_non_mapped_area nmc"
            + " WHERE fc.opening_id = :openingId AND nmc.forest_cover_id = fc.forest_cover_id"
            + " GROUP BY nmc.stocking_status_code, nmc.stocking_type_code",
        id(openingId),
        (rs, i) -> new StockingAreaSum(rs.getString(1), rs.getString(2), rs.getBigDecimal(3)));
  }

  /**
   * {@code c_fg_norm}: the opening's SSU net area joined to every declared FG
   * milestone (an SSU with several such milestones counts several times, as legacy).
   */
  public BigDecimal fgNormArea(long openingId) {
    return jdbc.queryForObject(
        "SELECT NVL(SUM(ssu.net_area), 0) FROM the.stocking_standard_unit ssu, the.stocking_milestone sm"
            + " WHERE sm.silv_milestone_type_code = 'FG' AND sm.declared_date IS NOT NULL"
            + " AND sm.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
            + " AND ssu.opening_id = :openingId",
        id(openingId), BigDecimal.class);
  }

  // ---- OPENING_LAND_STATUS rows ----

  /** {@code land_status_today}: revision of the first row dated today (no ORDER BY, as legacy). */
  public Optional<Long> todaysRevision(long openingId) {
    List<Long> rc = jdbc.queryForList(
        "SELECT revision_count FROM the.opening_land_status"
            + " WHERE TRUNC(opening_land_status_date) = TRUNC(SYSDATE) AND opening_id = :openingId"
            + " FETCH FIRST 1 ROWS ONLY",
        id(openingId), Long.class);
    return rc.stream().findFirst();
  }

  /** The latest row ({@code current_land_status_curr}). */
  public record LatestRow(LocalDateTime date, long revisionCount) {}

  /** {@code current_land_status_curr}: the row at {@code MAX(opening_land_status_date)} of the opening. */
  public Optional<LatestRow> latestRow(long openingId) {
    return jdbc.query(
        "SELECT opening_land_status_date, revision_count FROM the.opening_land_status"
            + " WHERE opening_id = :openingId AND opening_land_status_date ="
            + " (SELECT MAX(opening_land_status_date) FROM the.opening_land_status WHERE opening_id = :openingId)"
            + " FETCH FIRST 1 ROWS ONLY",
        id(openingId),
        (rs, i) -> new LatestRow(rs.getTimestamp(1).toLocalDateTime(), rs.getLong(2))).stream().findFirst();
  }

  /** {@code GET_LAND_STATUS_DATE}: {@code MAX(opening_land_status_date)}, empty when none. */
  public Optional<LocalDateTime> maxDate(long openingId) {
    Timestamp t = jdbc.queryForObject(
        "SELECT MAX(opening_land_status_date) FROM the.opening_land_status WHERE opening_id = :openingId",
        id(openingId), Timestamp.class);
    return Optional.ofNullable(t).map(Timestamp::toLocalDateTime);
  }

  private static MapSqlParameterSource areas(long openingId, LandStatusAreas a) {
    return id(openingId)
        .addValue("npUnn", a.npUnnArea()).addValue("npNat", a.npNatArea()).addValue("npFor", a.npForArea())
        .addValue("nsrNpl", a.nsrNplArea()).addValue("nsrNat", a.nsrNatArea()).addValue("nsrPl", a.nsrPlArea())
        .addValue("srArt", a.srArtArea()).addValue("srNat", a.srNatArea()).addValue("fgNorm", a.fgNormArea())
        .addValue("ncBr", a.ncBrArea()).addValue("mat", a.matArea());
  }

  static final String INSERT_SQL = "INSERT INTO the.opening_land_status (opening_id, opening_land_status_date,"
      + " np_unn_area, np_nat_area, np_for_area, nsr_npl_area, nsr_nat_area, nsr_pl_area, sr_art_area,"
      + " sr_nat_area, fg_norm_area, nc_br_area, mat_area, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count)"
      + " VALUES (:openingId, TRUNC(SYSDATE), :npUnn, :npNat, :npFor, :nsrNpl, :nsrNat, :nsrPl, :srArt,"
      + " :srNat, :fgNorm, :ncBr, :mat, :userId, SYSDATE, :userId, SYSDATE, 1)";

  /** {@code INSERT_LAND_STATUS} (296-357): today's row, dated {@code TRUNC(SYSDATE)}, revision 1. */
  public int insertToday(long openingId, LandStatusAreas a, String userId) {
    return jdbc.update(INSERT_SQL, areas(openingId, a).addValue("userId", userId));
  }

  static final String UPDATE_TODAY_SQL = "UPDATE the.opening_land_status SET " + AREA_SET
      + ", update_userid = :userId, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :openingId AND TRUNC(opening_land_status_date) = TRUNC(SYSDATE)"
      + " AND revision_count = :revisionCount";

  /**
   * {@code UPDATE_LAND_STATUS} with a user (384-403), as CREATE_LAND_STATUS calls it
   * ({@code p_opening_land_status_date => SYSDATE}): every row of the day.
   */
  public int updateToday(long openingId, LandStatusAreas a, String userId, long revisionCount) {
    return jdbc.update(UPDATE_TODAY_SQL,
        areas(openingId, a).addValue("userId", userId).addValue("revisionCount", revisionCount));
  }

  static final String UPDATE_AREAS_ONLY_SQL = "UPDATE the.opening_land_status SET " + AREA_SET
      + " WHERE opening_id = :openingId AND TRUNC(opening_land_status_date) = TRUNC(:landStatusDate)"
      + " AND revision_count = :revisionCount";

  /**
   * {@code UPDATE_LAND_STATUS} without a user (404-420): the 11 areas only; no
   * audit columns and no revision increment ("ptweb41522"). Every row of the given day.
   */
  public int updateAreasOnly(long openingId, LandStatusAreas a, LocalDateTime landStatusDate, long revisionCount) {
    return jdbc.update(UPDATE_AREAS_ONLY_SQL, areas(openingId, a)
        .addValue("landStatusDate", Timestamp.valueOf(landStatusDate))
        .addValue("revisionCount", revisionCount));
  }

  // ---- RESULTS_330_LAND_STATUS.GET ----

  /** Milestone counts of one type over the opening's SSUs. */
  public record MilestoneCounts(long total, long declared) {}

  /** The two counts of 330 GET for one milestone type (body lines 34-50 / 61-77 / 88-104). */
  public MilestoneCounts milestoneCounts(long openingId, String milestoneType) {
    return jdbc.queryForObject(
        "SELECT COUNT(*), COUNT(sm.declared_date) FROM the.stocking_standard_unit su, the.stocking_milestone sm"
            + " WHERE su.opening_id = :openingId AND su.stocking_standard_unit_id = sm.stocking_standard_unit_id"
            + " AND sm.silv_milestone_type_code = :type",
        id(openingId).addValue("type", milestoneType),
        (rs, i) -> new MilestoneCounts(rs.getLong(1), rs.getLong(2)));
  }

  /** One stored land-status row (raw values). */
  public record StoredRow(LocalDateTime date, BigDecimal npUnn, BigDecimal npNat, BigDecimal npFor,
      BigDecimal nsrNpl, BigDecimal nsrPl, BigDecimal nsrNat, BigDecimal srArt, BigDecimal srNat,
      BigDecimal mat, BigDecimal ncBr, BigDecimal fgNorm) {}

  /** The 330 cursor: the opening's rows, newest first. */
  public List<StoredRow> rows(long openingId) {
    return jdbc.query(
        "SELECT opening_land_status_date, np_unn_area, np_nat_area, np_for_area, nsr_npl_area, nsr_pl_area,"
            + " nsr_nat_area, sr_art_area, sr_nat_area, mat_area, nc_br_area, fg_norm_area"
            + " FROM the.opening_land_status WHERE opening_id = :openingId ORDER BY opening_land_status_date DESC",
        id(openingId),
        (rs, i) -> new StoredRow(rs.getTimestamp(1).toLocalDateTime(), rs.getBigDecimal(2), rs.getBigDecimal(3),
            rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
            rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11),
            rs.getBigDecimal(12)));
  }
}
