package ca.bc.gov.nrs.results.api.opening.stocking.history;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of RESULTS313 ({@code RESULTS_313_STOCKING_STD_HIS}, nr-mof-db
 * {@code PACKAGE_BODIES/V9.00808}) and RESULTS314 ({@code RESULTS_314_STCKNG_STD_HIS_DET},
 * {@code V9.00809}). Read-only.
 */
@Repository
public class StdsHistoryDao {

  /** The event columns shared by 313's list and 314's two event objects. */
  private static final String EVENT_COLUMNS = "seh.stocking_event_history_id, seh.results_audit_action_code,"
      + " seh.opening_amendment_number,"
      + " (SELECT COUNT(ssua.stocking_standard_unit_id) FROM the.stocking_standard_unit_archive ssua"
      + " WHERE ssua.stocking_event_history_id = seh.stocking_event_history_id) number_of_sus,"
      + " (SELECT SUM(ssua.net_area) FROM the.stocking_standard_unit_archive ssua"
      + " WHERE ssua.stocking_event_history_id = seh.stocking_event_history_id) total_nar,"
      + " NVL(oah.submitted_by_userid, seh.entry_userid) submitted_by, seh.results_submission_id,"
      + " TO_CHAR(NVL(oah.submitted_date, seh.amend_event_timestamp), 'YYYY-MM-DD HH:MI AM') amend_event_timestamp,"
      + " oah.app_ent_by_userid approved_by, TO_CHAR(oah.approve_date, 'YYYY-MM-DD') approve_date,"
      + " raac.description action_description"
      + " FROM the.stocking_event_history seh"
      + " LEFT JOIN the.opening_amendment_history oah ON oah.opening_id = seh.opening_id"
      + " AND oah.opening_amendment_number = seh.opening_amendment_number"
      + " JOIN the.results_audit_action_code raac ON raac.results_audit_action_code = seh.results_audit_action_code";

  /**
   * 313 {@code GET_LIST}: newest first. Legacy sorted by ENTRY_TIMESTAMP only; the event id is
   * added as a tie-breaker so the 50-row pages are stable (register R21 practice).
   */
  static final String LIST_SQL = "SELECT " + EVENT_COLUMNS
      + " WHERE seh.opening_id = :openingId ORDER BY seh.entry_timestamp DESC, seh.stocking_event_history_id DESC";

  /** 314 base / compare event object (the event must belong to the opening). */
  static final String EVENT_SQL = "SELECT " + EVENT_COLUMNS
      + " WHERE seh.stocking_event_history_id = :eventId AND seh.opening_id = :openingId";

  /** 314: the previous event by id (not by timestamp). */
  static final String PREVIOUS_EVENT_SQL = "SELECT MAX(stocking_event_history_id) FROM the.stocking_event_history"
      + " WHERE opening_id = :openingId AND stocking_event_history_id < :eventId";

  /** {@code validate_set_base_su} / {@code validate_set_comp_su}, first query. */
  static final String SU_IN_EVENT_SQL = "SELECT ssua.stocking_standard_unit_id"
      + " FROM the.stocking_event_history seh, the.stocking_standard_unit_archive ssua"
      + " WHERE seh.stocking_event_history_id = ssua.stocking_event_history_id"
      + " AND seh.stocking_event_history_id = :eventId AND ssua.stocking_standard_unit_id = :ssuId"
      + " AND seh.opening_id = :openingId";

  /** Their fallback, and step 6's MIN over both events: MIN(su) of the given events of the opening. */
  static final String MIN_SU_SQL = "SELECT MIN(ssua.stocking_standard_unit_id)"
      + " FROM the.stocking_event_history seh, the.stocking_standard_unit_archive ssua"
      + " WHERE seh.stocking_event_history_id = ssua.stocking_event_history_id"
      + " AND seh.opening_id = :openingId AND seh.stocking_event_history_id IN (:eventIds)";

  /** {@code p_openings_list}. */
  static final String SU_LIST_SQL = "SELECT DISTINCT ssua.stocking_standard_unit_id"
      + " FROM the.stocking_event_history seh, the.stocking_standard_unit_archive ssua"
      + " WHERE seh.stocking_event_history_id = ssua.stocking_event_history_id"
      + " AND seh.opening_id = :openingId AND seh.stocking_event_history_id IN (:eventIds)"
      + " ORDER BY ssua.stocking_standard_unit_id ASC";

  /** Step 5: no opening filter. */
  static final String COUNT_SUS_SQL = "SELECT COUNT(DISTINCT stocking_standard_unit_id)"
      + " FROM the.stocking_standard_unit_archive WHERE stocking_event_history_id IN (:eventIds)";

  /** Step 6: does the requested SU exist in the base event (no opening filter). */
  static final String SU_MATCHES_EVENT_SQL = "SELECT COUNT(*) FROM the.stocking_standard_unit_archive"
      + " WHERE stocking_event_history_id = :eventId AND stocking_standard_unit_id = :ssuId";

  /**
   * Steps 9/10: the detail object. {@code sea.stocking_event_history_id = :eventId} has no (+),
   * so an SU without an ecology archive row yields no row.
   */
  static final String DETAIL_SQL = "SELECT ssua.stocking_event_history_id, ssua.stocking_standard_unit_id,"
      + " ssua.standards_unit_id, ssua.standards_regime_id, ssua.net_area, ssua.max_allow_soil_disturbance_pct,"
      + " ssua.variance_ind, ssua.regen_delay_offset_yrs, ssua.regen_obligation_ind, ssua.no_regen_early_offset_yrs,"
      + " ssua.no_regen_late_offset_yrs, ssua.free_growing_early_offset_yrs, ssua.free_growing_late_offset_yrs,"
      + " ssua.amendment_rationale_comment, sr.standards_regime_name, TO_CHAR(sr.expiry_date, 'YYYY-MM-DD') expiry_date,"
      + " sr.standards_objective, sr.geographic_description, sea.bgc_zone_code, sea.bgc_subzone_code,"
      + " sea.bgc_variant, sea.bgc_phase, sea.bec_site_series, sea.bec_seral, sea.bec_site_type"
      + " FROM the.opening op, the.stocking_standard_unit_archive ssua, the.standards_regime sr,"
      + " the.stocking_ecology_archive sea"
      + " WHERE ssua.stocking_event_history_id = :eventId AND sea.stocking_event_history_id = :eventId"
      + " AND ssua.opening_id = :openingId AND ssua.stocking_standard_unit_id = :ssuId"
      + " AND op.opening_id = ssua.opening_id AND ssua.standards_regime_id = sr.standards_regime_id(+)"
      + " AND ssua.stocking_standard_unit_id = sea.stocking_standard_unit_id(+)";

  /** Steps 11/12: archived layers by layer id. */
  static final String LAYERS_SQL = "SELECT stocking_layer_id, stocking_layer_code, target_stocking,"
      + " min_horizontal_distance, min_pref_stocking_standard, min_post_spacing, max_post_spacing, max_conifer,"
      + " hght_relative_to_comp, tree_size_unit_code, residual_basal_area, min_stocking_standard"
      + " FROM the.stocking_layer_archive WHERE stocking_event_history_id = :eventId"
      + " AND stocking_standard_unit_id = :ssuId ORDER BY stocking_layer_id ASC";

  /** Their species (inner join on the species code table), preferred first, then by code. */
  static final String SPECIES_SQL = "SELECT slsa.stocking_layer_id, slsa.silv_tree_species_code, stsc.description,"
      + " slsa.min_height, slsa.preferred_ind"
      + " FROM the.stocking_layer_species_archive slsa, the.silv_tree_species_code stsc"
      + " WHERE slsa.stocking_event_history_id = :eventId AND slsa.stocking_standard_unit_id = :ssuId"
      + " AND slsa.silv_tree_species_code = stsc.silv_tree_species_code"
      + " ORDER BY slsa.stocking_layer_id, slsa.preferred_ind DESC, slsa.silv_tree_species_code ASC";

  private final NamedParameterJdbcTemplate jdbc;

  public StdsHistoryDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** One event row (313 list row / 314 event object), raw. */
  record EventRow(long id, String actionCode, Long amendmentNumber, long suCount, BigDecimal totalNar,
      String submittedBy, Long esfSubmissionId, String amendEventTimestamp, String approvedBy, String approveDate,
      String actionDescription) {}

  /** One detail object, raw. */
  record DetailRow(long eventId, long ssuId, String standardsUnitId, Long standardsRegimeId, BigDecimal netArea,
      BigDecimal maxSoilDist, String varianceInd, BigDecimal regenDelay, String regenObligationInd,
      BigDecimal nrEarly, BigDecimal nrLate, BigDecimal fgEarly, BigDecimal fgLate, String rationale,
      String regimeName, String expiryDate, String objective, String geographic, String bgcZoneCode,
      String bgcSubzoneCode, String bgcVariant, String bgcPhase, String becSiteSeries, String becSeral,
      String becSiteType) {}

  record LayerRow(long layerId, String code, BigDecimal targetStocking, BigDecimal minHorizontal,
      BigDecimal minPreferred, BigDecimal minPostSpacing, BigDecimal maxPostSpacing, BigDecimal maxConifer,
      BigDecimal relativeHeight, String treeSizeUnitCode, BigDecimal residualBasalArea,
      BigDecimal minStockingStandard) {}

  record SpeciesRow(long layerId, String code, String description, BigDecimal minHeight, String preferredInd) {}

  List<EventRow> events(long openingId) {
    return jdbc.query(LIST_SQL, new MapSqlParameterSource("openingId", openingId), (rs, i) -> event(rs));
  }

  Optional<EventRow> event(long openingId, long eventId) {
    return jdbc.query(EVENT_SQL, new MapSqlParameterSource("openingId", openingId).addValue("eventId", eventId),
        (rs, i) -> event(rs)).stream().findFirst();
  }

  Long previousEventId(long openingId, long eventId) {
    return jdbc.queryForObject(PREVIOUS_EVENT_SQL,
        new MapSqlParameterSource("openingId", openingId).addValue("eventId", eventId), Long.class);
  }

  boolean suInEvent(long openingId, long eventId, long ssuId) {
    return !jdbc.queryForList(SU_IN_EVENT_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("eventId", eventId).addValue("ssuId", ssuId), Long.class).isEmpty();
  }

  Long minSu(long openingId, List<Long> eventIds) {
    if (eventIds.isEmpty()) return null;
    return jdbc.queryForObject(MIN_SU_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("eventIds", eventIds), Long.class);
  }

  List<Long> suList(long openingId, List<Long> eventIds) {
    if (eventIds.isEmpty()) return List.of();
    return jdbc.queryForList(SU_LIST_SQL, new MapSqlParameterSource("openingId", openingId)
        .addValue("eventIds", eventIds), Long.class);
  }

  long countSus(List<Long> eventIds) {
    if (eventIds.isEmpty()) return 0;
    Long n = jdbc.queryForObject(COUNT_SUS_SQL, new MapSqlParameterSource("eventIds", eventIds), Long.class);
    return n == null ? 0 : n;
  }

  boolean suMatchesEvent(long eventId, long ssuId) {
    Long n = jdbc.queryForObject(SU_MATCHES_EVENT_SQL,
        new MapSqlParameterSource("eventId", eventId).addValue("ssuId", ssuId), Long.class);
    return n != null && n > 0;
  }

  /** The detail rows (legacy SELECT INTO: exactly one row or the side is empty). */
  List<DetailRow> details(long openingId, long eventId, long ssuId) {
    return jdbc.query(DETAIL_SQL, new MapSqlParameterSource("openingId", openingId).addValue("eventId", eventId)
        .addValue("ssuId", ssuId), (rs, i) -> new DetailRow(rs.getLong(1), rs.getLong(2), rs.getString(3),
            longOrNull(rs.getObject(4)), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getString(7),
            rs.getBigDecimal(8), rs.getString(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12),
            rs.getBigDecimal(13), rs.getString(14), rs.getString(15), rs.getString(16), rs.getString(17),
            rs.getString(18), rs.getString(19), rs.getString(20), rs.getString(21), rs.getString(22),
            rs.getString(23), rs.getString(24), rs.getString(25)));
  }

  List<LayerRow> layers(long eventId, long ssuId) {
    return jdbc.query(LAYERS_SQL, new MapSqlParameterSource("eventId", eventId).addValue("ssuId", ssuId),
        (rs, i) -> new LayerRow(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
            rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9),
            rs.getString(10), rs.getBigDecimal(11), rs.getBigDecimal(12)));
  }

  Map<Long, List<SpeciesRow>> species(long eventId, long ssuId) {
    Map<Long, List<SpeciesRow>> out = new LinkedHashMap<>();
    jdbc.query(SPECIES_SQL, new MapSqlParameterSource("eventId", eventId).addValue("ssuId", ssuId), rs -> {
      SpeciesRow r = new SpeciesRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
          rs.getString(5));
      out.computeIfAbsent(r.layerId(), k -> new ArrayList<>()).add(r);
    });
    return out;
  }

  private static EventRow event(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new EventRow(rs.getLong("stocking_event_history_id"), rs.getString("results_audit_action_code"),
        longOrNull(rs.getObject("opening_amendment_number")), rs.getLong("number_of_sus"),
        rs.getBigDecimal("total_nar"), rs.getString("submitted_by"), longOrNull(rs.getObject("results_submission_id")),
        rs.getString("amend_event_timestamp"), rs.getString("approved_by"), rs.getString("approve_date"),
        rs.getString("action_description"));
  }

  private static Long longOrNull(Object o) {
    return o instanceof Number n ? n.longValue() : null;
  }
}
