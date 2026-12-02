package ca.bc.gov.nrs.results.api.eventtracking;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Event and detail SQL of {@code RESULTS_615_EVENT_TRACK_DET.GET} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00845}); the client-tier header is shared with RESULTS610
 * ({@link Evt610Dao#clientTier}). Read-only. Spec: docs/legacy/plsql-catalog.md
 * "RESULTS_615_EVENT_TRACK_DET".
 */
@Repository
public class Evt615Dao {

  /**
   * Type O event header fields. Legacy read them in the tier SELECT INTO joined to the event; the
   * opening filter is new (legacy took the event id alone, see {@link Evt615Service}).
   */
  static final String OPENING_EVENT_SQL = "SELECT TO_CHAR(rae.action_date, " + Evt610Dao.DATE_TIME + "),"
      + " raac.description, rae.opening_amendment_number"
      + " FROM the.results_audit_event rae"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = rae.results_audit_action_code"
      + " WHERE rae.results_audit_event_id = :eventId AND rae.opening_id = :openingId";

  /** Type S event header: {@code convert_to_char(action_date)} uses the default 'YYYY-MM-DD' (no time). */
  static final String REGIME_EVENT_SQL = "SELECT TO_CHAR(rae.action_date, 'YYYY-MM-DD'), raac.description,"
      + " rae.opening_amendment_number"
      + " FROM the.results_audit_event rae"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = rae.results_audit_action_code"
      + " WHERE rae.results_audit_event_id = :eventId AND rae.standards_regime_id = :regimeId";

  private static final String DETAIL_COLUMNS = "rad.table_name, rad.column_name, rad.old_value, rad.new_value,"
      + " rad.business_identifier, TO_CHAR(rad.entry_timestamp, " + Evt610Dao.DATE_TIME + "), rad.entry_userid";

  /**
   * Type O audit trail, in entry order (the detail id is added as a tie-breaker: one save writes many
   * rows in the same second).
   */
  static final String OPENING_DETAILS_SQL = "SELECT " + DETAIL_COLUMNS
      + " FROM the.results_audit_detail rad WHERE rad.results_audit_event_id = :eventId"
      + " ORDER BY rad.entry_timestamp, rad.results_audit_detail_id";

  /** Type S audit trail: only when the event is the regime's. */
  static final String REGIME_DETAILS_SQL = "SELECT " + DETAIL_COLUMNS
      + " FROM the.results_audit_event rae"
      + " JOIN the.results_audit_detail rad ON rad.results_audit_event_id = rae.results_audit_event_id"
      + " WHERE rae.standards_regime_id = :regimeId AND rae.results_audit_event_id = :eventId"
      + " ORDER BY rad.entry_timestamp, rad.results_audit_detail_id";

  /** The event header fields (NULLs as read). */
  public record EventRow(String actionDate, String description, Long amendmentNumber) {
  }

  /** One RESULTS_AUDIT_DETAIL row (NULLs as read). */
  public record DetailRow(
      String tableName,
      String columnName,
      String oldValue,
      String newValue,
      String businessIdentifier,
      String entryTimestamp,
      String entryUserid) {
  }

  private static final RowMapper<EventRow> EVENT = (rs, i) -> {
    long amd = rs.getLong(3);
    return new EventRow(rs.getString(1), rs.getString(2), rs.wasNull() ? null : amd);
  };

  private static final RowMapper<DetailRow> DETAIL = (rs, i) -> new DetailRow(rs.getString(1), rs.getString(2),
      rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7));

  private final NamedParameterJdbcTemplate jdbc;

  public Evt615Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<EventRow> openingEvent(long openingId, long eventId) {
    return jdbc.query(OPENING_EVENT_SQL, new MapSqlParameterSource("openingId", openingId).addValue("eventId", eventId),
        EVENT).stream().findFirst();
  }

  public Optional<EventRow> regimeEvent(long regimeId, long eventId) {
    return jdbc.query(REGIME_EVENT_SQL, new MapSqlParameterSource("regimeId", regimeId).addValue("eventId", eventId),
        EVENT).stream().findFirst();
  }

  public List<DetailRow> openingDetails(long eventId) {
    return jdbc.query(OPENING_DETAILS_SQL, new MapSqlParameterSource("eventId", eventId), DETAIL);
  }

  public List<DetailRow> regimeDetails(long regimeId, long eventId) {
    return jdbc.query(REGIME_DETAILS_SQL,
        new MapSqlParameterSource("regimeId", regimeId).addValue("eventId", eventId), DETAIL);
  }
}
