package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The SU history snapshot for RESULTS313 and the SPA amendment number:
 * {@code RESULTS_STOCKING_STANDARD_UNIT.archive_stocking_standard} (V9.00894:422-516) with
 * {@code RESULTS_STOCKING_EVENT_HISTORY.is_frequency_exceeded / get_last_event_info / add} (V9.00885) and the
 * {@code *_ARC.add_archive / remove_archive} packages (V9.00895, V9.00881, V9.00884, V9.00888, V9.00890); and
 * {@code RESULTS_OPENING.create_amendment_history} (V9.00870:612-677). None of these tables is audited.
 */
@Repository
public class Su311ArchiveDao {

  private final NamedParameterJdbcTemplate jdbc;

  public Su311ArchiveDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * {@code create_amendment_history(opening, user, 'SPA', OUT n)}: the latest amendment number of the opening
   * entered in the last 24 hours with no later non-SPA stocking event is reused (its row stamped, revision + 1);
   * otherwise MAX+1 is inserted.
   */
  public int createAmendmentHistory(long openingId, String userId) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", openingId).addValue("user", userId);
    Integer reuse = jdbc.queryForObject("SELECT MAX(opening_amendment_number) FROM the.opening_amendment_history oah"
        + " WHERE opening_id = :id AND entry_timestamp BETWEEN SYSDATE - 1 AND SYSDATE"
        + " AND NOT EXISTS (SELECT stocking_event_history_id FROM the.stocking_event_history"
        + "   WHERE opening_amendment_id = oah.opening_id AND results_audit_action_code <> 'SPA'"
        + "   AND entry_timestamp > oah.entry_timestamp)", p, Integer.class);
    if (reuse == null) {
      Integer max = jdbc.queryForObject("SELECT MAX(opening_amendment_number) FROM the.opening_amendment_history"
          + " WHERE opening_id = :id", p, Integer.class);
      int next = (max == null ? 0 : max) + 1;
      jdbc.update("INSERT INTO the.opening_amendment_history (opening_id, opening_amendment_number,"
          + " amendment_userid, amendment_date, submitted_by_userid, app_ent_by_userid, approve_date, entry_userid,"
          + " entry_timestamp, update_userid, update_timestamp, revision_count)"
          + " VALUES (:id, :n, :user, SYSDATE, NULL, NULL, NULL, :user, SYSDATE, :user, SYSDATE, 1)",
          p.addValue("n", next));
      return next;
    }
    jdbc.update("UPDATE the.opening_amendment_history SET update_userid = :user, update_timestamp = SYSDATE,"
        + " revision_count = revision_count + 1 WHERE opening_id = :id AND opening_amendment_number = :n",
        p.addValue("n", reuse));
    return reuse;
  }

  /**
   * {@code archive_stocking_standard(opening, action, amendment number, NULL, user)}: a new STOCKING_EVENT_HISTORY
   * row unless the opening's latest event is this user's, has this action and (for MIN/COR/VAR/SPA) is less than
   * a day old; a reused event's archive rows are deleted. Then every SU of the opening (with its geometry,
   * ecology, layers and species) is copied into the archive tables. The reused event's no-op UPDATE is not
   * reproduced (it matched no row).
   */
  public void archive(long openingId, String actionCode, Integer amendmentNumber, String userId) {
    archive(openingId, actionCode, amendmentNumber, null, userId);
  }

  /**
   * {@code archive_stocking_standard} with {@code p_results_submission_id}: the XML submission (phase 9,
   * {@code RESULTS_PROCESS_XML.process_standards}) stamps its submission id on a new STOCKING_EVENT_HISTORY row;
   * the online screens pass NULL.
   */
  public void archive(long openingId, String actionCode, Integer amendmentNumber, Long submissionId, String userId) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", openingId).addValue("action", actionCode)
        .addValue("user", userId).addValue("amd", amendmentNumber).addValue("sub", submissionId, java.sql.Types.NUMERIC);
    boolean exceeded = frequencyExceeded(openingId, actionCode, userId);
    List<Map<String, Object>> last = jdbc.queryForList("SELECT stocking_event_history_id, results_audit_action_code"
        + " FROM the.stocking_event_history seh WHERE seh.opening_id = :id AND seh.stocking_event_history_id ="
        + " (SELECT MAX(stocking_event_history_id) FROM the.stocking_event_history WHERE opening_id = :id)", p);
    Long eventId = last.isEmpty() ? null : ((Number) last.get(0).get("STOCKING_EVENT_HISTORY_ID")).longValue();
    String lastAction = last.isEmpty() ? null : (String) last.get(0).get("RESULTS_AUDIT_ACTION_CODE");
    // IF (l_current_action_code <> p_action_code OR is_threshold_exceeded): NULL <> x is unknown.
    boolean differs = lastAction != null && !lastAction.equals(actionCode);
    if (differs || exceeded) {
      eventId = jdbc.getJdbcTemplate().queryForObject("SELECT the.seh_seq.NEXTVAL FROM dual", Long.class);
      jdbc.update("INSERT INTO the.stocking_event_history (stocking_event_history_id, opening_id,"
          + " results_audit_action_code, opening_amendment_number, opening_amendment_id, submitted_userid,"
          + " results_submission_id, amend_event_timestamp, entry_userid, entry_timestamp, revision_count)"
          + " VALUES (:event, :id, :action, :amd, :id, :user, :sub, SYSDATE, :user, SYSDATE, 1)",
          p.addValue("event", eventId));
    } else if (eventId != null) {
      MapSqlParameterSource e = new MapSqlParameterSource("event", eventId);
      jdbc.update("DELETE FROM the.stocking_layer_species_archive WHERE stocking_event_history_id = :event", e);
      jdbc.update("DELETE FROM the.stocking_layer_archive WHERE stocking_event_history_id = :event", e);
      jdbc.update("DELETE FROM the.stocking_ecology_archive WHERE stocking_event_history_id = :event", e);
      jdbc.update("DELETE FROM the.stocking_standard_geom_archive WHERE stocking_event_history_id = :event", e);
      jdbc.update("DELETE FROM the.stocking_standard_unit_archive WHERE stocking_event_history_id = :event", e);
    }
    addArchive(eventId, openingId, exceeded);
  }

  /**
   * {@code is_frequency_exceeded}: true unless the opening's latest event is this user's and (same action and,
   * for MIN/COR/VAR/SPA, under a whole day old (RESULTS_GET_SYSDATE_DIFF 'DAY' &lt; 1)); AMD always true.
   */
  boolean frequencyExceeded(long openingId, String actionCode, String userId) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT seh.results_audit_action_code,"
            + " CASE WHEN SYSDATE - seh.amend_event_timestamp >= 1 THEN 'Y' ELSE 'N' END day_old"
            + " FROM the.stocking_event_history seh WHERE seh.opening_id = :id AND seh.entry_userid = :user"
            + " AND seh.stocking_event_history_id = (SELECT MAX(stocking_event_history_id)"
            + "   FROM the.stocking_event_history seh2 WHERE seh2.opening_id = :id)",
        new MapSqlParameterSource("id", openingId).addValue("user", userId));
    if (r.isEmpty()) return true;
    String previous = (String) r.get(0).get("RESULTS_AUDIT_ACTION_CODE");
    boolean dayOld = "Y".equals(r.get(0).get("DAY_OLD"));
    if (List.of("MIN", "COR", "VAR", "SPA").contains(actionCode) && dayOld) return true;
    if (previous != null && !previous.equals(actionCode)) return true;
    return "AMD".equals(actionCode);
  }

  /**
   * The five {@code add_archive} steps for every SU of the opening. The SU row carries the obligation offsets
   * ({@code DERIVE_SU_OBLIGATION_OFFSET}) and {@code GET_LATEST_RATIONALE_COMMENT}.
   */
  void addArchive(long eventId, long openingId, boolean exceeded) {
    MapSqlParameterSource p = new MapSqlParameterSource("event", eventId).addValue("id", openingId);
    List<Map<String, Object>> sus = jdbc.queryForList("SELECT * FROM the.stocking_standard_unit WHERE opening_id = :id",
        p);
    for (Map<String, Object> su : sus) {
      long ssu = ((Number) su.get("STOCKING_STANDARD_UNIT_ID")).longValue();
      String comment = latestRationaleComment(eventId, ssu, exceeded, (String) su.get("UPDATE_USERID"));
      jdbc.update("INSERT INTO the.stocking_standard_unit_archive (stocking_event_history_id,"
              + " stocking_standard_unit_id, opening_id, standards_unit_id, standards_regime_id, net_area,"
              + " max_allow_soil_disturbance_pct, variance_ind, entry_userid, entry_timestamp, update_userid,"
              + " update_timestamp, revision_count, amendment_rationale_comment, regen_obligation_ind,"
              + " regen_delay_offset_yrs, no_regen_early_offset_yrs, no_regen_late_offset_yrs,"
              + " free_growing_early_offset_yrs, free_growing_late_offset_yrs)"
              + " SELECT :event, ssu.stocking_standard_unit_id, ssu.opening_id, ssu.standards_unit_id,"
              + " ssu.standards_regime_id, ssu.net_area, ssu.max_allow_soil_disturbance_pct, ssu.variance_ind,"
              + " ssu.entry_userid, ssu.entry_timestamp, ssu.update_userid, ssu.update_timestamp, ssu.revision_count,"
              + " :comment,"
              + " CASE WHEN EXISTS (SELECT 1 FROM the.stocking_milestone sm WHERE sm.stocking_standard_unit_id ="
              + "   ssu.stocking_standard_unit_id AND sm.silv_milestone_type_code = 'NR') THEN 'N' ELSE 'Y' END,"
              + " (SELECT MAX(late_offset_years) FROM the.stocking_milestone WHERE stocking_standard_unit_id ="
              + "   ssu.stocking_standard_unit_id AND silv_milestone_type_code = 'RG'),"
              + " (SELECT MAX(early_offset_years) FROM the.stocking_milestone WHERE stocking_standard_unit_id ="
              + "   ssu.stocking_standard_unit_id AND silv_milestone_type_code = 'NR'),"
              + " (SELECT MAX(late_offset_years) FROM the.stocking_milestone WHERE stocking_standard_unit_id ="
              + "   ssu.stocking_standard_unit_id AND silv_milestone_type_code = 'NR'),"
              + " (SELECT MAX(early_offset_years) FROM the.stocking_milestone WHERE stocking_standard_unit_id ="
              + "   ssu.stocking_standard_unit_id AND silv_milestone_type_code = 'FG'),"
              + " (SELECT MAX(late_offset_years) FROM the.stocking_milestone WHERE stocking_standard_unit_id ="
              + "   ssu.stocking_standard_unit_id AND silv_milestone_type_code = 'FG')"
              + " FROM the.stocking_standard_unit ssu WHERE ssu.stocking_standard_unit_id = :ssu",
          new MapSqlParameterSource("event", eventId).addValue("ssu", ssu).addValue("comment", comment));
    }
    String ofOpening = " WHERE EXISTS (SELECT 1 FROM the.stocking_standard_unit s"
        + " WHERE s.stocking_standard_unit_id = x.stocking_standard_unit_id AND s.opening_id = :id)";
    jdbc.update("INSERT INTO the.stocking_standard_geom_archive (stocking_standard_unit_id, stocking_event_history_id,"
        + " geometry, feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey,"
        + " observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp,"
        + " revision_count) SELECT x.stocking_standard_unit_id, :event, x.geometry, x.feature_area,"
        + " x.feature_perimeter, x.capture_method_code, x.data_source_code, x.feature_class_skey, x.observation_date,"
        + " x.data_quality_comment, x.entry_userid, x.entry_timestamp, x.update_userid, x.update_timestamp,"
        + " x.revision_count FROM the.stocking_standard_geometry x" + ofOpening, p);
    jdbc.update("INSERT INTO the.stocking_ecology_archive (stocking_event_history_id, stocking_standard_unit_id,"
        + " stocking_ecology_id, opening_id, bec_region_code, bgc_zone_code, bgc_subzone_code, bgc_variant,"
        + " bgc_phase, bec_site_series, bec_site_type, bec_seral, entry_userid, entry_timestamp, update_userid,"
        + " update_timestamp, revision_count) SELECT :event, x.stocking_standard_unit_id, x.stocking_ecology_id,"
        + " x.opening_id, x.bec_region_code, x.bgc_zone_code, x.bgc_subzone_code, x.bgc_variant, x.bgc_phase,"
        + " x.bec_site_series, x.bec_site_type, x.bec_seral, x.entry_userid, x.entry_timestamp, x.update_userid,"
        + " x.update_timestamp, x.revision_count FROM the.stocking_ecology x" + ofOpening, p);
    jdbc.update("INSERT INTO the.stocking_layer_archive (stocking_event_history_id, stocking_standard_unit_id,"
        + " stocking_layer_id, opening_id, stocking_layer_code, target_stocking, residual_basal_area,"
        + " min_horizontal_distance, min_pref_stocking_standard, min_post_spacing, min_stocking_standard,"
        + " max_post_spacing, max_conifer, hght_relative_to_comp, tree_size_unit_code, entry_userid,"
        + " entry_timestamp, update_userid, update_timestamp, revision_count) SELECT :event,"
        + " x.stocking_standard_unit_id, x.stocking_layer_id, x.opening_id, x.stocking_layer_code, x.target_stocking,"
        + " x.residual_basal_area, x.min_horizontal_distance, x.min_pref_stocking_standard, x.min_post_spacing,"
        + " x.min_stocking_standard, x.max_post_spacing, x.max_conifer, x.hght_relative_to_comp,"
        + " x.tree_size_unit_code, x.entry_userid, x.entry_timestamp, x.update_userid, x.update_timestamp,"
        + " x.revision_count FROM the.stocking_layer x" + ofOpening, p);
    jdbc.update("INSERT INTO the.stocking_layer_species_archive (stocking_event_history_id, stocking_standard_unit_id,"
        + " stocking_layer_id, silv_tree_species_code, species_order, preferred_ind, min_height, entry_userid,"
        + " entry_timestamp, update_userid, update_timestamp, revision_count) SELECT :event,"
        + " x.stocking_standard_unit_id, sls.stocking_layer_id, sls.silv_tree_species_code, sls.species_order,"
        + " sls.preferred_ind, sls.min_height, sls.entry_userid, sls.entry_timestamp, sls.update_userid,"
        + " sls.update_timestamp, sls.revision_count FROM the.stocking_layer x, the.stocking_layer_species sls"
        + ofOpening + " AND x.stocking_layer_id = sls.stocking_layer_id", p);
  }

  /**
   * {@code GET_LATEST_RATIONALE_COMMENT}: the SU's rationale comments by the SU's last updater entered or updated
   * from one minute before the event. A new event (threshold 'Y') takes the single one; with several, the one
   * whose id is the SU's latest link (when that one does not qualify legacy raised NO_DATA_FOUND out of the
   * handler, failing the save: kept). A reused event joins them all with CHR(13) (VARCHAR2(4000)).
   */
  String latestRationaleComment(long eventId, long ssu, boolean exceeded, String updateUserId) {
    MapSqlParameterSource p = new MapSqlParameterSource("event", eventId).addValue("ssu", ssu)
        .addValue("user", updateUserId);
    String candidates = "SELECT sc.silviculture_comment_id, sc.comment_text FROM the.stocking_comment_link scl,"
        + " the.silviculture_comment sc, (SELECT entry_timestamp - (1/1440) t0 FROM the.stocking_event_history"
        + "   WHERE stocking_event_history_id = :event) seh"
        + " WHERE scl.silviculture_comment_id = sc.silviculture_comment_id AND scl.stocking_standard_unit_id = :ssu"
        + " AND sc.update_userid = :user AND (sc.entry_timestamp >= seh.t0 OR sc.update_timestamp >= seh.t0)"
        + " ORDER BY sc.silviculture_comment_id";
    List<Map<String, Object>> rows = jdbc.queryForList(candidates, p);
    if (exceeded) {
      if (rows.isEmpty()) return null;
      if (rows.size() == 1) return (String) rows.get(0).get("COMMENT_TEXT");
      Long maxLink = jdbc.queryForObject("SELECT MAX(silviculture_comment_id) FROM the.stocking_comment_link"
          + " WHERE stocking_standard_unit_id = :ssu", p, Long.class);
      for (Map<String, Object> r : rows) {
        if (maxLink != null && maxLink == ((Number) r.get("SILVICULTURE_COMMENT_ID")).longValue()) {
          return (String) r.get("COMMENT_TEXT");
        }
      }
      throw new IllegalStateException("GET_LATEST_RATIONALE_COMMENT: NO_DATA_FOUND in the TOO_MANY_ROWS handler"
          + " (legacy raised it to the caller), SU " + ssu);
    }
    StringBuilder b = null;
    for (Map<String, Object> r : rows) {
      String t = (String) r.get("COMMENT_TEXT");
      if (b == null) {
        // l_rationale_comment IS NULL: a NULL text keeps the accumulator NULL.
        if (t != null) b = new StringBuilder(t);
      } else {
        b.append('\r').append(t == null ? "" : t);
      }
    }
    if (b == null) return null;
    if (b.length() > 4000) {
      throw new IllegalStateException("GET_LATEST_RATIONALE_COMMENT: VARCHAR2(4000) overflow (legacy ORA-06502)");
    }
    return b.toString();
  }
}
