package ca.bc.gov.nrs.results.api.eventtracking;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_610_EVENT_TRACK_HIST.GET} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00844}) and the shared header / event reads of
 * {@code RESULTS_615_EVENT_TRACK_DET.GET} ({@code V9.00845}). Read-only. Spec:
 * docs/legacy/plsql-catalog.md "RESULTS_610_EVENT_TRACK_HIST", "RESULTS_615_EVENT_TRACK_DET".
 */
@Repository
public class Evt610Dao {

  /** {@code Sil_Date_Conversion.convert_to_char(x, 'YYYY-MM-DD HH:MIAM', 'Y')}. */
  static final String DATE_TIME = "'YYYY-MM-DD HH:MIAM'";

  /**
   * Client tiers R and O of the header: the prime licence's cut block client of the type. The
   * client view is outer-joined, so client number and name are NULL when it has no row (legacy
   * selected {@code fc.client_number}, not {@code cbc.client_number}).
   */
  static final String CUT_BLOCK_CLIENT_TIER_SQL = "SELECT cboa.cutting_permit_id, cboa.timber_mark,"
      + " cboa.cut_block_id, cboa.forest_file_id, fc.client_number, cbc.client_locn_code, fc.client_name"
      + " FROM the.cut_block_open_admin cboa"
      + " JOIN the.cut_block_client cbc ON cbc.cb_skey = cboa.cb_skey"
      + " LEFT JOIN the.v_client_public fc ON fc.client_number = cbc.client_number"
      + " WHERE cboa.opening_id = :openingId AND cboa.opening_prime_licence_ind = 'Y'"
      + " AND cbc.cut_block_client_type_code = :clientType";

  /** Client tier A of the header: the prime licence's forest file client of type A. */
  static final String FOREST_FILE_CLIENT_TIER_SQL = "SELECT cboa.cutting_permit_id, cboa.timber_mark,"
      + " cboa.cut_block_id, cboa.forest_file_id, fc.client_number, ffc.client_locn_code, fc.client_name"
      + " FROM the.cut_block_open_admin cboa"
      + " JOIN the.forest_file_client ffc ON ffc.forest_file_id = cboa.forest_file_id"
      + " LEFT JOIN the.v_client_public fc ON fc.client_number = ffc.client_number"
      + " WHERE cboa.opening_id = :openingId AND cboa.opening_prime_licence_ind = 'Y'"
      + " AND ffc.forest_file_client_type_code = 'A'";

  private static final String AUDIT_EVENT_COLUMNS = "rae.action_date trans_date,"
      + " TO_CHAR(rae.action_date, " + DATE_TIME + ") event_date_time, rae.entry_userid user_name,"
      + " raac.description event, rae.description description, rae.xml_submission_id xml_file_name,"
      + " DECODE(rae.email_sent_ind, 'Y', 'Yes', 'No') email_sent_ind, rae.user_id sent_to,"
      + " rae.results_audit_event_id audit_event_id, rae.opening_amendment_number,"
      + " CAST(NULL AS NUMBER) stocking_event_history_id"
      + " FROM the.results_audit_event rae"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = rae.results_audit_action_code";

  /**
   * Type O list: the opening's audit events and its stocking event history rows (whose description
   * is the action description and whose e-mail indicator is NULL, not 'No'), newest first by the raw
   * date. Legacy ordered by the date only; the ids are added as tie-breakers so the 50-row pages
   * are stable (register R21 practice).
   */
  static final String OPENING_EVENTS_SQL = "SELECT * FROM ("
      + "SELECT " + AUDIT_EVENT_COLUMNS + " WHERE rae.opening_id = :openingId"
      + " UNION ALL"
      + " SELECT seh.amend_event_timestamp, TO_CHAR(seh.amend_event_timestamp, " + DATE_TIME + "),"
      + " seh.entry_userid, raac.description, raac.description, seh.results_submission_id, NULL, NULL,"
      + " CAST(NULL AS NUMBER), seh.opening_amendment_number, seh.stocking_event_history_id"
      + " FROM the.stocking_event_history seh"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = seh.results_audit_action_code"
      + " WHERE seh.opening_id = :openingId)"
      + " ORDER BY trans_date DESC, audit_event_id DESC NULLS LAST, stocking_event_history_id DESC";

  /** Type S list: the regime's audit events, newest first (id tie-breaker added). */
  static final String REGIME_EVENTS_SQL = "SELECT " + AUDIT_EVENT_COLUMNS
      + " WHERE rae.standards_regime_id = :regimeId"
      + " ORDER BY rae.action_date DESC, rae.results_audit_event_id DESC";

  /** Type S header. */
  static final String REGIME_HEADER_SQL = "SELECT standards_regime_id, standards_regime_name, standards_objective"
      + " FROM the.standards_regime WHERE standards_regime_id = :regimeId";

  /** The popup text of an opening's audit event (the list's {@code rae.description}). */
  static final String OPENING_EVENT_DESCRIPTION_SQL = "SELECT rae.description FROM the.results_audit_event rae"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = rae.results_audit_action_code"
      + " WHERE rae.results_audit_event_id = :eventId AND rae.opening_id = :openingId";

  /** The popup text of an opening's stocking event history row (the list showed the action description). */
  static final String STOCKING_EVENT_DESCRIPTION_SQL = "SELECT raac.description FROM the.stocking_event_history seh"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = seh.results_audit_action_code"
      + " WHERE seh.stocking_event_history_id = :eventId AND seh.opening_id = :openingId";

  /** The popup text of a regime's audit event. */
  static final String REGIME_EVENT_DESCRIPTION_SQL = "SELECT rae.description FROM the.results_audit_event rae"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = rae.results_audit_action_code"
      + " WHERE rae.results_audit_event_id = :eventId AND rae.standards_regime_id = :regimeId";

  /** One list row as read; the service formats it. */
  public record EventRow(
      Long amendmentNumber,
      String eventDateTime,
      String userName,
      String event,
      String description,
      String xmlFileName,
      String emailSentInd,
      String sentTo,
      Long auditEventId,
      Long stockingEventHistoryId) {
  }

  /** One client-tier header row (NULLs as read). */
  public record HeaderRow(
      String cuttingPermitId,
      String timberMark,
      String cutBlockId,
      String forestFileId,
      String clientNumber,
      String location,
      String clientName) {
  }

  /** The type S header (NULLs as read). */
  public record RegimeRow(long id, String name, String objective) {
  }

  private final NamedParameterJdbcTemplate jdbc;

  public Evt610Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The rows of one client tier: {@code R} or {@code O} (cut block client), {@code A} (forest file client). */
  public List<HeaderRow> clientTier(long openingId, String tier) {
    MapSqlParameterSource p = new MapSqlParameterSource("openingId", openingId);
    String sql = "A".equals(tier) ? FOREST_FILE_CLIENT_TIER_SQL : CUT_BLOCK_CLIENT_TIER_SQL;
    if (!"A".equals(tier)) p.addValue("clientType", tier);
    return jdbc.query(sql, p, (rs, i) -> new HeaderRow(rs.getString(1), rs.getString(2), rs.getString(3),
        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)));
  }

  public List<EventRow> openingEvents(long openingId) {
    return jdbc.query(OPENING_EVENTS_SQL, new MapSqlParameterSource("openingId", openingId), Evt610Dao::eventRow);
  }

  public List<EventRow> regimeEvents(long regimeId) {
    return jdbc.query(REGIME_EVENTS_SQL, new MapSqlParameterSource("regimeId", regimeId), Evt610Dao::eventRow);
  }

  public Optional<RegimeRow> regime(long regimeId) {
    return jdbc.query(REGIME_HEADER_SQL, new MapSqlParameterSource("regimeId", regimeId),
        (rs, i) -> new RegimeRow(rs.getLong(1), rs.getString(2), rs.getString(3))).stream().findFirst();
  }

  /** An opening audit event's description; empty when the event is not the opening's. */
  public Optional<String> openingEventDescription(long openingId, long auditEventId) {
    return first(OPENING_EVENT_DESCRIPTION_SQL,
        new MapSqlParameterSource("openingId", openingId).addValue("eventId", auditEventId));
  }

  /** A stocking event history row's description; empty when it is not the opening's. */
  public Optional<String> stockingEventDescription(long openingId, long stockingEventHistoryId) {
    return first(STOCKING_EVENT_DESCRIPTION_SQL,
        new MapSqlParameterSource("openingId", openingId).addValue("eventId", stockingEventHistoryId));
  }

  /** A regime audit event's description; empty when the event is not the regime's. */
  public Optional<String> regimeEventDescription(long regimeId, long auditEventId) {
    return first(REGIME_EVENT_DESCRIPTION_SQL,
        new MapSqlParameterSource("regimeId", regimeId).addValue("eventId", auditEventId));
  }

  private Optional<String> first(String sql, MapSqlParameterSource p) {
    // A row with a NULL description is found (Optional of ""), unlike a missing row.
    return jdbc.query(sql, p, (rs, i) -> {
      String s = rs.getString(1);
      return s == null ? "" : s;
    }).stream().findFirst();
  }

  private static EventRow eventRow(ResultSet rs, int i) throws SQLException {
    return new EventRow(longOrNull(rs, "opening_amendment_number"), rs.getString("event_date_time"),
        rs.getString("user_name"), rs.getString("event"), rs.getString("description"),
        rs.getString("xml_file_name"), rs.getString("email_sent_ind"), rs.getString("sent_to"),
        longOrNull(rs, "audit_event_id"), longOrNull(rs, "stocking_event_history_id"));
  }

  static Long longOrNull(ResultSet rs, String column) throws SQLException {
    long v = rs.getLong(column);
    return rs.wasNull() ? null : v;
  }
}
