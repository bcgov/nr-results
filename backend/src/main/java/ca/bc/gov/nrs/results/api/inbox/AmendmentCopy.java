package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDates;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311ArchiveDao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The stocking copy of {@code RESULTS_201_INBOX_SRCH.APPROVE_AMENDMENT} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00793__RESULTS_201_INBOX_SRCH.sql:1605-2055}; docs/legacy/plsql-catalog.md
 * "RESULTS_201_INBOX_SRCH.APPROVE_AMENDMENT" steps 3-6): {@code prepare_for_copy}, {@code copy_amendment},
 * {@code RESULTS_STANDARDS.recalc_standards_from_geom} and {@code delete_stocking_amendment}.
 *
 * <p>The caller runs all of it with auditing off ({@link AuditService#stop()}, legacy
 * {@code set_auditing_enabled_ind('N')}), so the stocking triggers, including the geometry trigger
 * {@code RESULTS_SSG_AR_IUD_TRG} (gate: auditing on), recorded nothing; the only audit is the per-SU
 * "MIL" event around {@code UPDATE_SU_MILESTONES} ({@link #updateExistingSuMilestones}). The
 * {@code audit.record} calls below are therefore no-ops kept only where the shared DAOs make them.
 * SQL unverified against Oracle.
 */
@Component
public class AmendmentCopy {

  /** SU ids of the live opening that the amendment no longer has ("gone"). */
  static final String GONE = "SELECT stocking_standard_unit_id FROM the.stocking_standard_unit WHERE opening_id = :id"
      + " MINUS SELECT stocking_standard_unit_id FROM the.stocking_standard_unit_amd WHERE opening_id = :id";

  // prepare_for_copy (STOCKING_STANDARD_UNIT is kept: comments may be linked to it)
  static final String P1 = "DELETE FROM the.stocking_layer_species WHERE stocking_layer_id IN"
      + " (SELECT stocking_layer_id FROM the.stocking_layer WHERE opening_id = :id)";
  static final String P2 = "DELETE FROM the.stocking_layer WHERE opening_id = :id";
  static final String P3 = "DELETE FROM the.stocking_ecology WHERE opening_id = :id";

  // copy_amendment: the SUs deleted by the amendment
  static final String C1 = "DELETE FROM the.stocking_comment_link WHERE stocking_standard_unit_id IN (" + GONE + ")";
  /** Runs after C1, so it matches nothing (the comments are orphaned): legacy order, kept. */
  static final String C2 = "DELETE FROM the.silviculture_comment WHERE silviculture_comment_id IN"
      + " (SELECT l.silviculture_comment_id FROM the.stocking_comment_link l, the.stocking_standard_unit s"
      + " WHERE s.opening_id = :id AND s.stocking_standard_unit_id = l.stocking_standard_unit_id"
      + " AND s.stocking_standard_unit_id IN (" + GONE + "))";
  static final String C3 = "DELETE FROM the.stocking_milestone_cmt_link WHERE stocking_standard_unit_id IN ("
      + GONE + ")";
  /** After C3: matches nothing, as legacy. */
  static final String C4 = "DELETE FROM the.silviculture_comment WHERE silviculture_comment_id IN"
      + " (SELECT l.silviculture_comment_id FROM the.stocking_milestone_cmt_link l, the.stocking_standard_unit s"
      + " WHERE s.opening_id = :id AND s.stocking_standard_unit_id = l.stocking_standard_unit_id"
      + " AND s.stocking_standard_unit_id IN (" + GONE + "))";
  static final String C5 = "DELETE FROM the.stocking_milestone WHERE stocking_standard_unit_id IN (" + GONE + ")";
  /** Live geometry of a gone SU, or of an SU whose amendment carries new geometry. */
  static final String C6 = "DELETE FROM the.stocking_standard_geometry WHERE stocking_standard_unit_id IN ("
      + GONE + ") OR stocking_standard_unit_id IN (SELECT ssag.stocking_standard_unit_id"
      + " FROM the.stocking_standard_unit_amd ssam, the.stocking_standard_amd_geometry ssag"
      + " WHERE ssam.stocking_standard_unit_id = ssag.stocking_standard_unit_id AND ssam.opening_id = :id)";
  /** Alert 101203. */
  static final String C7 = "UPDATE the.forest_cover SET stocking_standard_unit_id = NULL WHERE opening_id = :id"
      + " AND stocking_standard_unit_id IN (" + GONE + ")";
  static final String C8 = "DELETE FROM the.stocking_standard_unit WHERE opening_id = :id"
      + " AND stocking_standard_unit_id IN (" + GONE + ")";

  /** amd_cur (ordered by SU id here; legacy had no ORDER BY). */
  static final String AMD_CUR = "SELECT CASE WHEN s.stocking_standard_unit_id IS NULL THEN 'Y' ELSE 'N' END new_rec,"
      + " a.stocking_standard_unit_id, a.standards_regime_id, a.regen_delay_offset_yrs, a.regen_obligation_ind,"
      + " a.no_regen_early_offset_yrs, a.no_regen_late_offset_yrs, a.free_growing_early_offset_yrs,"
      + " a.free_growing_late_offset_yrs,"
      + " NVL(a.no_regen_early_offset_yrs, a.free_growing_early_offset_yrs) early_offset_yrs,"
      + " NVL(a.no_regen_late_offset_yrs, a.free_growing_late_offset_yrs) late_offset_yrs,"
      + " a.update_userid, s.revision_count su_revision_count"
      + " FROM the.stocking_standard_unit_amd a, the.stocking_standard_unit s"
      + " WHERE a.opening_id = :id AND s.stocking_standard_unit_id(+) = a.stocking_standard_unit_id"
      + " ORDER BY a.stocking_standard_unit_id";

  /** {@code RESULTS_STOCKING_STANDARD_UNIT.add/change}'s max soil disturbance: 5 when a regime has none. */
  static final String SOIL = "CASE WHEN a.standards_regime_id IS NULL THEN a.max_allow_soil_disturbance_pct"
      + " ELSE NVL(a.max_allow_soil_disturbance_pct, 5) END";

  /** {@code RESULTS_STOCKING_STANDARD_UNIT.add} of a new SU: ids, audit columns and revision from the AMD row. */
  static final String SU_ADD = "INSERT INTO the.stocking_standard_unit (stocking_standard_unit_id, opening_id,"
      + " standards_unit_id, standards_regime_id, net_area, max_allow_soil_disturbance_pct, variance_ind,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT a.stocking_standard_unit_id, a.opening_id, a.standards_unit_id, a.standards_regime_id, a.net_area, "
      + SOIL + ", a.variance_ind, a.entry_userid, a.entry_timestamp, a.update_userid, a.update_timestamp,"
      + " a.revision_count FROM the.stocking_standard_unit_amd a WHERE a.stocking_standard_unit_id = :ssu";

  /**
   * {@code RESULTS_STOCKING_STANDARD_UNIT.change} at the live revision; update user and time from the AMD row.
   * 0 rows only set the package's own error, which copy_amendment never read: ignored, as legacy.
   */
  static final String SU_CHANGE = "UPDATE the.stocking_standard_unit s SET (standards_regime_id, standards_unit_id,"
      + " net_area, max_allow_soil_disturbance_pct, variance_ind, update_userid, update_timestamp) ="
      + " (SELECT a.standards_regime_id, a.standards_unit_id, a.net_area, " + SOIL + ", a.variance_ind,"
      + " a.update_userid, a.update_timestamp FROM the.stocking_standard_unit_amd a"
      + " WHERE a.stocking_standard_unit_id = s.stocking_standard_unit_id),"
      + " revision_count = revision_count + 1 WHERE s.stocking_standard_unit_id = :ssu AND s.revision_count = :rc";

  /** {@code RESULTS_STOCKING_STANDARD_GEOM.add_amendment}: AMD geometry of the opening's (now live) SUs. */
  static final String GEOMETRY = "INSERT INTO the.stocking_standard_geometry (stocking_standard_unit_id, geometry,"
      + " feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey,"
      + " observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) SELECT stocking_standard_unit_id, geometry, feature_area, feature_perimeter,"
      + " capture_method_code, data_source_code, feature_class_skey, observation_date, data_quality_comment,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_standard_amd_geometry ssag WHERE EXISTS (SELECT stocking_standard_unit_id"
      + " FROM the.stocking_standard_unit WHERE stocking_standard_unit_id = ssag.stocking_standard_unit_id"
      + " AND opening_id = :id)";

  static final String ECOLOGY = "INSERT INTO the.stocking_ecology (stocking_ecology_id, opening_id,"
      + " stocking_standard_unit_id, bec_region_code, bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase,"
      + " bec_site_series, bec_site_type, bec_seral, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) SELECT stocking_ecology_id, opening_id, stocking_standard_unit_id, bec_region_code,"
      + " bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_ecology_amd WHERE opening_id = :id";

  static final String LAYER = "INSERT INTO the.stocking_layer (stocking_layer_id, stocking_standard_unit_id,"
      + " opening_id, stocking_layer_code, target_stocking, residual_basal_area, min_horizontal_distance,"
      + " min_pref_stocking_standard, min_post_spacing, min_stocking_standard, max_post_spacing, max_conifer,"
      + " hght_relative_to_comp, tree_size_unit_code, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count) SELECT stocking_layer_id, stocking_standard_unit_id, opening_id,"
      + " stocking_layer_code, target_stocking, residual_basal_area, min_horizontal_distance,"
      + " min_pref_stocking_standard, min_post_spacing, min_stocking_standard, max_post_spacing, max_conifer,"
      + " hght_relative_to_comp, tree_size_unit_code, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count FROM the.stocking_layer_amd WHERE opening_id = :id";

  static final String SPECIES = "INSERT INTO the.stocking_layer_species (stocking_layer_id, species_order,"
      + " silv_tree_species_code, preferred_ind, min_height, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count) SELECT stocking_layer_id, species_order, silv_tree_species_code,"
      + " preferred_ind, min_height, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count"
      + " FROM the.stocking_layer_species_amd WHERE stocking_layer_id IN (SELECT stocking_layer_id"
      + " FROM the.stocking_layer_amd WHERE opening_id = :id)";

  /** insert_rationale_comment's cursor. */
  static final String RATIONALES = "SELECT stocking_standard_unit_id, amendment_rationale_comment, update_userid,"
      + " update_timestamp FROM the.stocking_standard_unit_amd WHERE opening_id = :id"
      + " AND amendment_rationale_comment IS NOT NULL ORDER BY stocking_standard_unit_id";
  static final String NEXT_COMMENT_ID = "SELECT the.silvc_seq.NEXTVAL FROM dual";
  /** {@code RESULTS_SILVICULTURE_COMMENT.add}: update_timestamp SYSDATE (the AMD time is commented out). */
  static final String COMMENT_ADD = "INSERT INTO the.silviculture_comment (silviculture_comment_id, comment_date,"
      + " silv_comment_source_code, silv_comment_type_code, comment_text, entry_userid, entry_timestamp,"
      + " update_userid, update_timestamp, revision_count) VALUES (:cid, :at, 'SU', 'STOCKING', :text, :user, :at,"
      + " :user, SYSDATE, 1)";
  static final String COMMENT_LINK = "INSERT INTO the.stocking_comment_link (silviculture_comment_id,"
      + " stocking_standard_unit_id) VALUES (:cid, :ssu)";

  /** recalc_standards_from_geom's cursor (the FOR UPDATE lock is all that remains of it). */
  static final String RECALC_LOCK = "SELECT fc.forest_cover_id FROM the.forest_cover fc, the.forest_cover_geometry"
      + " fcgeom WHERE fc.opening_id = :id AND fcgeom.forest_cover_id = fc.forest_cover_id"
      + " FOR UPDATE OF fc.stocking_standard_unit_id, fc.update_userid, fc.update_timestamp, fc.revision_count";

  // delete_stocking_amendment
  static final String D1 = "DELETE FROM the.stocking_layer_species_amd WHERE stocking_layer_id IN"
      + " (SELECT stocking_layer_id FROM the.stocking_layer_amd WHERE opening_id = :id)";
  static final String D2 = "DELETE FROM the.stocking_layer_amd WHERE opening_id = :id";
  static final String D3 = "DELETE FROM the.stocking_ecology_amd WHERE opening_id = :id";
  static final String D4 = "DELETE FROM the.stocking_standard_amd_geometry WHERE stocking_standard_unit_id IN"
      + " (SELECT stocking_standard_unit_id FROM the.stocking_standard_unit_amd WHERE opening_id = :id)";
  static final String D5 = "DELETE FROM the.stocking_standard_unit_amd WHERE opening_id = :id";

  /** {@code INSERT_MILESTONE} (as {@code Su311MilestoneDao}: extent_feasible_declared_ind 'N'). */
  static final String MILESTONE_INSERT = "INSERT INTO the.stocking_milestone (stocking_standard_unit_id,"
      + " silv_milestone_type_code, early_offset_years, late_offset_years, due_early_date, due_late_date,"
      + " entry_timestamp, entry_userid, revision_count, update_timestamp, update_userid,"
      + " extent_feasible_declared_ind) VALUES (:ssu, :type, :early, :late, :dueEarly, :dueLate, SYSDATE, :user, 1,"
      + " SYSDATE, :user, 'N')";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final Su311MilestoneDao milestones;
  private final Su311ArchiveDao archive;

  public AmendmentCopy(NamedParameterJdbcTemplate jdbc, AuditService audit, Su311MilestoneDao milestones,
      Su311ArchiveDao archive) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.milestones = milestones;
    this.archive = archive;
  }

  /** {@code prepare_for_copy}: the live species, layers and ecology of the opening. */
  public void prepareForCopy(long openingId) {
    MapSqlParameterSource id = id(openingId);
    jdbc.update(P1, id);
    jdbc.update(P2, id);
    jdbc.update(P3, id);
  }

  /**
   * {@code copy_amendment(opening, err, amendment number)}: removes the SUs the amendment deleted, adds or
   * changes the others with their milestones, copies geometry, ecology, layers and species, adds the
   * rationale comments and archives the result as an 'AMD' stocking event.
   */
  public void copyAmendment(long openingId, Integer amendmentNumber) {
    MapSqlParameterSource id = id(openingId);
    for (String sql : List.of(C1, C2, C3, C4, C5, C6, C7, C8)) {
      jdbc.update(sql, id);
    }
    String lastUpdateUser = null;
    for (Map<String, Object> a : jdbc.queryForList(AMD_CUR, id)) {
      long ssu = ((Number) a.get("STOCKING_STANDARD_UNIT_ID")).longValue();
      String amdUser = (String) a.get("UPDATE_USERID");
      lastUpdateUser = amdUser;
      UserContext asAmdUser = userFor(amdUser);
      if ("Y".equals(a.get("NEW_REC"))) {
        jdbc.update(SU_ADD, new MapSqlParameterSource("ssu", ssu));
        createMilestones(openingId, ssu, longOrNull(a.get("STANDARDS_REGIME_ID")),
            (String) a.get("REGEN_OBLIGATION_IND"), intOrNull(a.get("REGEN_DELAY_OFFSET_YRS")),
            intOrNull(a.get("EARLY_OFFSET_YRS")), intOrNull(a.get("LATE_OFFSET_YRS")), asAmdUser);
      } else {
        jdbc.update(SU_CHANGE, new MapSqlParameterSource("ssu", ssu).addValue("rc", a.get("SU_REVISION_COUNT")));
        updateExistingSuMilestones(openingId, ssu, a, asAmdUser);
      }
    }
    jdbc.update(GEOMETRY, id);
    jdbc.update(ECOLOGY, id);
    jdbc.update(LAYER, id);
    jdbc.update(SPECIES, id);
    insertRationaleComments(openingId);
    // PT#25246: the stocking event history, entered by the last AMD row's updater.
    archive.archive(openingId, "AMD", amendmentNumber, lastUpdateUser);
  }

  /**
   * The existing-SU branch: {@code CALCULATE_OBLIGATION_IND} (before), then (PT#36244) a nested 'MIL'
   * "Milestone was modified." event by the AMD row's updater, {@code UPDATE_SU_MILESTONES} audited under it,
   * {@code DELETE_EMPTY_EVENT}, and the previous audit settings (auditing off) restored.
   */
  void updateExistingSuMilestones(long openingId, long ssu, Map<String, Object> a, UserContext asAmdUser) {
    String oldObligation = milestones.obligation(ssu);
    AuditContext saved = audit.preserve();
    AuditContext mil = audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", "Milestone was modified.",
        asAmdUser.userId()));
    milestones.updateSuMilestones(openingId, ssu, (String) a.get("REGEN_OBLIGATION_IND"), oldObligation,
        intOrNull(a.get("REGEN_DELAY_OFFSET_YRS")), intOrNull(a.get("FREE_GROWING_EARLY_OFFSET_YRS")),
        intOrNull(a.get("FREE_GROWING_LATE_OFFSET_YRS")), intOrNull(a.get("NO_REGEN_EARLY_OFFSET_YRS")),
        intOrNull(a.get("NO_REGEN_LATE_OFFSET_YRS")), asAmdUser);
    audit.deleteEmptyEvent(mil.eventId());
    audit.recover(saved);
  }

  /**
   * {@code RESULTS_MILESTONES.CREATE_MILESTONES(opening, ssu, regime, obligation, delay, early, late, user, NULL)}:
   * with an obligation, {@code CREATE_MILESTONES_NO_REGIME} with the AMD offsets (PH; RG + FG for 'Y', NR for
   * 'N'); without, the regime's milestones ({@link Su311MilestoneDao#createMilestones}, which also covers "no
   * regime and no obligation": PH, RG, FG with no offsets).
   */
  void createMilestones(long openingId, long ssu, Long regimeId, String obligation, Integer delay, Integer early,
      Integer late, UserContext user) {
    if (obligation == null) {
      milestones.createMilestones(openingId, ssu, regimeId, user);
      return;
    }
    insertMilestone(openingId, ssu, "PH", null, null, user);
    if ("Y".equals(obligation)) {
      insertMilestone(openingId, ssu, "RG", null, delay, user);
      insertMilestone(openingId, ssu, "FG", early, late, user);
    } else if ("N".equals(obligation)) {
      insertMilestone(openingId, ssu, "NR", early, late, user);
    }
  }

  /** {@code CALCULATE_DATA} + {@code INSERT_MILESTONE}. */
  void insertMilestone(long openingId, long ssu, String type, Integer early, Integer late, UserContext user) {
    MilestoneDates.Due due = MilestoneDates.due(type, MilestoneDates.anchorDate(jdbc, openingId, type), early, late);
    jdbc.update(MILESTONE_INSERT, new MapSqlParameterSource("ssu", ssu).addValue("type", type)
        .addValue("early", early).addValue("late", late)
        .addValue("dueEarly", sqlDate(due.early())).addValue("dueLate", sqlDate(due.late()))
        .addValue("user", user.userId()));
    // Auditing is off here (legacy: set_auditing_enabled_ind('N')): RESULTS_SM_AR_IUD_TRG wrote nothing.
  }

  /** {@code insert_rationale_comment}: one SU comment per AMD rationale (the "Amendment #n:" prefix is commented out). */
  void insertRationaleComments(long openingId) {
    for (Map<String, Object> r : jdbc.queryForList(RATIONALES, id(openingId))) {
      Long cid = jdbc.queryForObject(NEXT_COMMENT_ID, new MapSqlParameterSource(), Long.class);
      jdbc.update(COMMENT_ADD, new MapSqlParameterSource("cid", cid)
          .addValue("at", r.get("UPDATE_TIMESTAMP"))
          .addValue("text", r.get("AMENDMENT_RATIONALE_COMMENT"))
          .addValue("user", r.get("UPDATE_USERID")));
      jdbc.update(COMMENT_LINK, new MapSqlParameterSource("cid", cid).addValue("ssu", r.get("STOCKING_STANDARD_UNIT_ID")));
    }
  }

  /**
   * {@code RESULTS_STANDARDS.recalc_standards_from_geom}: for each FC polygon with geometry,
   * {@code RESULTS_SPATIAL_UTIL.calculate_su} — which always returns NULL ("This feature has been rolled
   * back") — so {@code v_su != NVL(old, -9999999999)} is never true and nothing is updated. Only the cursor's
   * row lock remains.
   */
  public void recalcStandardsFromGeom(long openingId) {
    jdbc.queryForList(RECALC_LOCK, id(openingId));
  }

  /** {@code delete_stocking_amendment}: the opening's *_AMD stocking rows. */
  public void deleteStockingAmendment(long openingId) {
    MapSqlParameterSource id = id(openingId);
    for (String sql : List.of(D1, D2, D3, D4, D5)) {
      jdbc.update(sql, id);
    }
  }

  /** The AMD row's updater as the acting user (legacy passed {@code amd_rec.update_userid}). */
  static UserContext userFor(String userId) {
    return new UserContext(userId, null, true, null, "", "", "");
  }

  private static MapSqlParameterSource id(long openingId) {
    return new MapSqlParameterSource("id", openingId);
  }

  private static Date sqlDate(LocalDate d) {
    return d == null ? null : Date.valueOf(d);
  }

  static Integer intOrNull(Object o) {
    return o == null ? null : ((Number) o).intValue();
  }

  static Long longOrNull(Object o) {
    return o == null ? null : ((Number) o).longValue();
  }
}
