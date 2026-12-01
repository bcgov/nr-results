package ca.bc.gov.nrs.results.api.opening.delete;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The standalone procedure {@code RESULTS_DELETE_OPENING(p_opening_id, p_revision_count, p_update_userid,
 * p_error_message)} (nr-mof-db {@code PROCEDURES/V202610091457.10__RESULTS_DELETE_OPENING.sql};
 * docs/legacy/plsql-catalog.md §"RESULTS_DELETE_OPENING"): two guards, then the 31-step cascade in the
 * legacy order, plus the register R4 additions (attachments and s.108 relief applications, which legacy
 * never deleted, so the delete failed on {@code OA_O_FK} / {@code SRA_ATU_FK} / {@code SRA_OAH_FK}).
 *
 * <p>Must run inside the caller's transaction with the caller's DEL audit event active
 * ({@code RESULTS_301_OPENING_INQUIRY.MAINLINE('REMOVE')} inserted it before calling the procedure); the
 * audited tables get their trigger's details through {@link AuditService#record}. The activity, SU and opening
 * geometry deletes (steps 4, 11f, 23) get the {@code RESULTS_ATUG/SSG/OG_AR_IUD_TRG} geometry audit
 * ({@link GeoAudit}, EN gate: whenever an event is active, as with 301's DEL event); forest cover geometry has no
 * audit trigger.
 *
 * <p>Returns the object-storage keys of the deleted attachment and map-image rows; the caller removes
 * those objects only after commit (register T5).
 */
@Component
public class OpeningDeleteCascade {

  /** {@code results.web.usr.database.record.activities.exist}. */
  public static final String ACTIVITIES_EXIST = "results.web.usr.database.record.activities.exist";
  /** {@code results.web.usr.database.record.sparRequest.exist}. */
  public static final String SPAR_REQUEST_EXIST = "results.web.usr.database.record.sparRequest.exist";

  private static final String ATUS_OF_OPENING =
      "SELECT activity_treatment_unit_id FROM the.activity_treatment_unit WHERE opening_id = :id";
  private static final String SSUS_OF_OPENING =
      "SELECT stocking_standard_unit_id FROM the.stocking_standard_unit WHERE opening_id = :id";
  /** R4: the opening's s.108 applications (by activity, or by amendment of this opening). */
  private static final String SRAS_OF_OPENING =
      "SELECT silv_relief_application_id FROM the.silv_relief_application"
          + " WHERE activity_treatment_unit_id IN (" + ATUS_OF_OPENING + ") OR amendment_opening_id = :id";

  // ── guards ────────────────────────────────────────────────────────────
  static final String GUARD_ACTIVITIES =
      "SELECT COUNT(*) FROM the.activity_treatment_unit WHERE opening_id = :id AND results_ind = 'Y' AND ROWNUM = 1";
  static final String GUARD_SPAR = "SELECT COUNT(*) FROM the.spar_request WHERE opening_id = :id AND ROWNUM = 1";

  // ── steps 1-5 ─────────────────────────────────────────────────────────
  static final String S1_SELECT = "SELECT * FROM the.planting_rslt WHERE activity_treatment_unit_id IN ("
      + ATUS_OF_OPENING + ")";
  static final String S1 = "DELETE FROM the.planting_rslt WHERE activity_treatment_unit_id IN ("
      + ATUS_OF_OPENING + ")";
  static final String S2_SELECT = "SELECT t.*, RAWTOHEX(t.activity_tu_map_image_guid) object_key"
      + " FROM the.activity_tu_map_image t WHERE t.activity_treatment_unit_id IN (" + ATUS_OF_OPENING + ")";
  static final String S2 = "DELETE FROM the.activity_tu_map_image WHERE activity_treatment_unit_id IN ("
      + ATUS_OF_OPENING + ")";
  static final String S3 = "DELETE FROM the.activity_tu_comment_link WHERE activity_treatment_unit_id IN ("
      + ATUS_OF_OPENING + ")";
  static final String S4 = "DELETE FROM the.activity_treatment_geometry WHERE activity_treatment_unit_id IN ("
      + ATUS_OF_OPENING + " AND results_ind = 'N')";
  /** The rows step 4 deletes, one geometry audit each (the trigger fired per row) when auditing is on. */
  static final String S4_IDS = "SELECT activity_treatment_unit_id FROM the.activity_treatment_geometry"
      + " WHERE activity_treatment_unit_id IN (" + ATUS_OF_OPENING + " AND results_ind = 'N')"
      + " ORDER BY activity_treatment_unit_id";
  static final String R4_RIP = "DELETE FROM the.results_inbox_preview WHERE silv_relief_application_id IN ("
      + SRAS_OF_OPENING + ")";
  static final String R4_FRPA_KEYS = "SELECT RAWTOHEX(results_frpa_attachment_guid) FROM the.results_frpa_attachment"
      + " WHERE silv_relief_application_id IN (" + SRAS_OF_OPENING + ")";
  static final String R4_FRPA = "DELETE FROM the.results_frpa_attachment WHERE silv_relief_application_id IN ("
      + SRAS_OF_OPENING + ")";
  static final String R4_SRAR = "DELETE FROM the.silv_relief_atu_regime WHERE silv_relief_application_id IN ("
      + SRAS_OF_OPENING + ")";
  static final String R4_SRA = "DELETE FROM the.silv_relief_application WHERE activity_treatment_unit_id IN ("
      + ATUS_OF_OPENING + ") OR amendment_opening_id = :id";
  static final String S5_SELECT = "SELECT * FROM the.activity_treatment_unit WHERE opening_id = :id AND results_ind = 'N'";
  static final String S5 = "DELETE FROM the.activity_treatment_unit WHERE opening_id = :id AND results_ind = 'N'";

  // ── steps 7-9 ─────────────────────────────────────────────────────────
  static final String S7 = "DELETE FROM the.forhealth_rslt WHERE opening_id = :id";
  static final String S8_IDS = "SELECT forest_cover_id FROM the.forest_cover WHERE opening_id = :id ORDER BY forest_cover_id";
  static final String S8A = "DELETE FROM the.forest_cover_layer_species WHERE forest_cover_id = :fc";
  static final String S8B = "DELETE FROM the.forhealth_rslt WHERE forest_cover_id = :fc";
  static final String S8C = "DELETE FROM the.forest_cover_layer WHERE forest_cover_id = :fc";
  static final String S8D = "DELETE FROM the.forest_cover_non_mapped_area WHERE forest_cover_id = :fc";
  static final String S8E_INIT = "SELECT revision_count FROM the.forest_cover_geometry WHERE forest_cover_id = :fc";
  static final String S8E = "DELETE FROM the.forest_cover_geometry WHERE forest_cover_id = :fc AND revision_count = :rc";
  static final String S9 = "DELETE FROM the.forest_cover WHERE opening_id = :id";

  // ── steps 10-11 ───────────────────────────────────────────────────────
  static final String S10 = "SELECT COUNT(*) FROM the.stocking_milestone WHERE stocking_standard_unit_id IN ("
      + SSUS_OF_OPENING + ")";
  static final String S11_IDS = SSUS_OF_OPENING + " ORDER BY stocking_standard_unit_id";
  static final String S11A_IDS = "SELECT stocking_layer_id FROM the.stocking_layer WHERE stocking_standard_unit_id = :ssu"
      + " ORDER BY stocking_layer_id";
  static final String S11A_SELECT = "SELECT * FROM the.stocking_layer_species WHERE stocking_layer_id = :sl";
  static final String S11A = "DELETE FROM the.stocking_layer_species WHERE stocking_layer_id = :sl";
  static final String S11B_SELECT = "SELECT * FROM the.stocking_layer WHERE stocking_standard_unit_id = :ssu";
  static final String S11B = "DELETE FROM the.stocking_layer WHERE stocking_standard_unit_id = :ssu";
  static final String S11C = "DELETE FROM the.stocking_milestone_cmt_link WHERE stocking_standard_unit_id = :ssu";
  static final String S11D_SELECT = "SELECT * FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu";
  static final String S11D = "DELETE FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu";
  static final String S11E = "DELETE FROM the.stocking_comment_link WHERE stocking_standard_unit_id = :ssu";
  static final String S11F_INIT = "SELECT revision_count FROM the.stocking_standard_geometry"
      + " WHERE stocking_standard_unit_id = :ssu";
  static final String S11F = "DELETE FROM the.stocking_standard_geometry WHERE stocking_standard_unit_id = :ssu"
      + " AND revision_count = :rc";

  // ── steps 12-23 ───────────────────────────────────────────────────────
  static final String S12_KEYS = "SELECT RAWTOHEX(forest_cover_map_image_guid) FROM the.forest_cover_map_image"
      + " WHERE opening_id = :id";
  static final String S12 = "DELETE FROM the.forest_cover_map_image WHERE opening_id = :id";
  static final String S13_SELECT = "SELECT * FROM the.stocking_ecology WHERE opening_id = :id";
  static final String S13 = "DELETE FROM the.stocking_ecology WHERE opening_id = :id";
  static final String S14_SELECT = "SELECT * FROM the.stocking_standard_unit WHERE opening_id = :id";
  static final String S14 = "DELETE FROM the.stocking_standard_unit WHERE opening_id = :id";
  static final String S15 = "DELETE FROM the.opening_land_status WHERE opening_id = :id";
  static final String S16 = "DELETE FROM the.opening_comment_link WHERE opening_id = :id";
  static final String S17 = "DELETE FROM the.results_inbox_preview WHERE opening_id = :id"
      + " OR opening_amalgamation_id IN (SELECT oa.opening_amalgamation_id"
      + " FROM the.opening_amalgamation oa, the.amalgamated_opening ao"
      + " WHERE oa.opening_amalgamation_id = ao.opening_amalgamation_id"
      + " AND (oa.opening_id = :id OR ao.opening_id = :id))";
  static final String S18_SELECT = "SELECT t.*, RAWTOHEX(t.opening_map_image_guid) object_key"
      + " FROM the.opening_map_image t WHERE t.opening_id = :id";
  static final String S18 = "DELETE FROM the.opening_map_image WHERE opening_id = :id";
  private static final String INCOMPLETE_TENURE = " AND NOT (forest_file_id IS NOT NULL"
      + " AND cutting_permit_id IS NOT NULL AND cut_block_id IS NOT NULL)";
  static final String S19_SELECT = "SELECT * FROM the.cut_block_open_admin WHERE opening_id = :id" + INCOMPLETE_TENURE;
  static final String S19 = "DELETE FROM the.cut_block_open_admin WHERE opening_id = :id" + INCOMPLETE_TENURE;
  static final String S20_SELECT = "SELECT * FROM the.cut_block_open_admin WHERE opening_id = :id";
  static final String S20 = "UPDATE the.cut_block_open_admin SET opening_id = NULL, opening_gross_area = NULL,"
      + " opening_prime_licence_ind = NULL, update_userid = :user, update_timestamp = SYSDATE,"
      + " revision_count = revision_count + 1 WHERE opening_id = :id";
  static final String S20_ROW = "SELECT * FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :pk";
  static final String S21 = "DELETE FROM the.amalgamated_opening WHERE opening_id = :id";
  static final String S22 = "DELETE FROM the.opening_amalgamation WHERE opening_id = :id";
  static final String S23_INIT = "SELECT revision_count FROM the.opening_geometry WHERE opening_id = :id";
  static final String S23_SEA = "DELETE FROM the.opening_slope_aspect_elevation WHERE opening_id = :id";
  static final String S23 = "DELETE FROM the.opening_geometry WHERE opening_id = :id AND revision_count = :rc";

  // ── steps 24-31 ───────────────────────────────────────────────────────
  static final String S24 = "DELETE FROM the.stocking_layer_species_archive slsa WHERE EXISTS (SELECT 1"
      + " FROM the.stocking_layer_archive sla WHERE sla.opening_id = :id"
      + " AND sla.stocking_layer_id = slsa.stocking_layer_id)";
  static final String S25 = "DELETE FROM the.stocking_layer_archive WHERE opening_id = :id";
  static final String S26 = "DELETE FROM the.stocking_ecology_archive WHERE opening_id = :id";
  static final String S27 = "DELETE FROM the.stocking_standard_geom_archive ssga WHERE EXISTS (SELECT 1"
      + " FROM the.stocking_standard_unit_archive ssua WHERE ssua.opening_id = :id"
      + " AND ssua.stocking_standard_unit_id = ssga.stocking_standard_unit_id)";
  static final String S28 = "DELETE FROM the.stocking_standard_unit_archive WHERE opening_id = :id";
  static final String S29 = "DELETE FROM the.stocking_event_history WHERE opening_id = :id";
  static final String S30 = "DELETE FROM the.opening_amendment_history WHERE opening_id = :id";
  static final String R4_OA_KEYS = "SELECT RAWTOHEX(opening_attachment_guid) FROM the.opening_attachment"
      + " WHERE opening_id = :id";
  static final String R4_OA = "DELETE FROM the.opening_attachment WHERE opening_id = :id";
  static final String S31_SELECT = "SELECT * FROM the.opening WHERE opening_id = :id";
  static final String S31 = "DELETE FROM the.opening WHERE opening_id = :id AND revision_count = :rc";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final AuditScope auditScope;
  private final DeleteMilestoneRecalc milestones;
  private final GeoAudit geoAudit;

  public OpeningDeleteCascade(NamedParameterJdbcTemplate jdbc, AuditService audit, AuditScope auditScope,
      DeleteMilestoneRecalc milestones, GeoAudit geoAudit) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.auditScope = auditScope;
    this.milestones = milestones;
    this.geoAudit = geoAudit;
  }

  /**
   * Deletes the opening and everything under it, legacy order. Throws (rolling the transaction back) on
   * a guard, a geometry revision mismatch, a milestone rewrite failure, or a stale opening revision.
   *
   * @return object keys (flat upper-case GUIDs) of deleted attachments and map images
   */
  public List<String> delete(long openingId, Long revisionCount, UserContext user) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId);
    List<String> objectKeys = new ArrayList<>();

    // Guards: nothing is deleted when they fail.
    if (count(GUARD_ACTIVITIES, id) > 0) throw new BusinessRuleException(RuleViolation.error(ACTIVITIES_EXIST));
    if (count(GUARD_SPAR, id) > 0) throw new BusinessRuleException(RuleViolation.error(SPAR_REQUEST_EXIST));

    auditedDelete("PLANTING_RSLT", S1_SELECT, S1, id);                                   // 1
    objectKeys.addAll(keysOf(auditedDelete("ACTIVITY_TU_MAP_IMAGE", S2_SELECT, S2, id))); // 2 (T5)
    jdbc.update(S3, id);                                                                 // 3
    if (geoAudit.active()) {                                                             // 4
      for (Long atu : jdbc.queryForList(S4_IDS, id, Long.class)) {
        geoAudit.beforeDelete(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, atu);
      }
    }
    jdbc.update(S4, id);
    // R4 (Fix): s.108 relief applications reference the ATUs (SRA_ATU_FK) and amendments (SRA_OAH_FK).
    jdbc.update(R4_RIP, id);                                                             // R4a RIP_SRA_FK
    objectKeys.addAll(jdbc.queryForList(R4_FRPA_KEYS, id, String.class));
    jdbc.update(R4_FRPA, id);                                                            // R4b RFATTACH_SRA_FK
    jdbc.update(R4_SRAR, id);                                                            // R4c SRAR_SRA_FK
    jdbc.update(R4_SRA, id);                                                             // R4d
    auditedDelete("ACTIVITY_TREATMENT_UNIT", S5_SELECT, S5, id);                         // 5

    milestones.updateOpeningMilestones(openingId, user);                                 // 6 (PT#34409)

    jdbc.update(S7, id);                                                                 // 7
    for (Long fc : jdbc.queryForList(S8_IDS, id, Long.class)) {                          // 8
      MapSqlParameterSource f = new MapSqlParameterSource("fc", fc);
      jdbc.update(S8A, f);
      jdbc.update(S8B, f);
      jdbc.update(S8C, f);
      jdbc.update(S8D, f);
      geometryRemove(S8E_INIT, S8E, f, null, fc);
    }
    jdbc.update(S9, id);                                                                 // 9

    long milestoneCount = count(S10, id);                                                // 10
    for (Long ssu : jdbc.queryForList(S11_IDS, id, Long.class)) {                        // 11
      MapSqlParameterSource s = new MapSqlParameterSource("ssu", ssu);
      for (Long sl : jdbc.queryForList(S11A_IDS, s, Long.class)) {
        auditedDelete("STOCKING_LAYER_SPECIES", S11A_SELECT, S11A, new MapSqlParameterSource("sl", sl));
      }
      auditedDelete("STOCKING_LAYER", S11B_SELECT, S11B, s);
      jdbc.update(S11C, s);
      if (milestoneCount > 0) {
        // PT#36244: the milestone deletes are audited under a MIL event, then the DEL event is restored.
        AuditContext saved = auditScope.preserve();
        audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", "Milestone was modified.", user.userId()));
        auditedDelete("STOCKING_MILESTONE", S11D_SELECT, S11D, s);
        auditScope.recover(saved);
      }
      jdbc.update(S11E, s);
      geometryRemove(S11F_INIT, S11F, s, GeoTable.STOCKING_STANDARD_GEOMETRY, ssu);
    }

    // T5: map image objects are removed after commit, never before the row.
    objectKeys.addAll(jdbc.queryForList(S12_KEYS, id, String.class));                   // 12
    jdbc.update(S12, id);
    auditedDelete("STOCKING_ECOLOGY", S13_SELECT, S13, id);                              // 13
    auditedDelete("STOCKING_STANDARD_UNIT", S14_SELECT, S14, id);                        // 14
    jdbc.update(S15, id);                                                                // 15
    jdbc.update(S16, id);                                                                // 16
    jdbc.update(S17, id);                                                                // 17
    objectKeys.addAll(keysOf(auditedDelete("OPENING_MAP_IMAGE", S18_SELECT, S18, id)));  // 18
    auditedDelete("CUT_BLOCK_OPEN_ADMIN", S19_SELECT, S19, id);                          // 19
    releaseTenures(id, user);                                                            // 20
    jdbc.update(S21, id);                                                                // 21
    jdbc.update(S22, id);                                                                // 22
    List<Long> og = jdbc.queryForList(S23_INIT, id, Long.class);                     // 23
    if (!og.isEmpty() && og.get(0) != null) {
      jdbc.update(S23_SEA, id);
      geoAudit.beforeDelete(GeoTable.OPENING_GEOMETRY, openingId);
      RevisionCheck.requireOneRow(jdbc.update(S23, new MapSqlParameterSource("id", openingId)
          .addValue("rc", og.get(0))));
    }
    jdbc.update(S24, id);                                                                // 24
    jdbc.update(S25, id);                                                                // 25
    jdbc.update(S26, id);                                                                // 26
    jdbc.update(S27, id);                                                                // 27
    jdbc.update(S28, id);                                                                // 28
    jdbc.update(S29, id);                                                                // 29
    jdbc.update(S30, id);                                                                // 30
    // R4 (Fix): attachments (OA_O_FK) made the final delete fail.
    objectKeys.addAll(jdbc.queryForList(R4_OA_KEYS, id, String.class));                 // R4e
    jdbc.update(R4_OA, id);

    List<Map<String, Object>> opening = jdbc.queryForList(S31_SELECT, id);               // 31
    int rows = jdbc.update(S31, new MapSqlParameterSource("id", openingId).addValue("rc", revisionCount));
    RevisionCheck.requireOneRow(rows, RevisionCheck.modified("RESULTS_201_INBOX_SRCH", "REMOVE", "OPENING"));
    audit.record("OPENING", "D", opening.get(0), null);
    return objectKeys.stream().filter(k -> k != null && !k.isBlank()).toList();
  }

  /** Step 20: tenures with a complete licence/CP/block are released to FTA, not deleted. */
  private void releaseTenures(MapSqlParameterSource id, UserContext user) {
    List<Map<String, Object>> before = jdbc.queryForList(S20_SELECT, id);
    jdbc.update(S20, new MapSqlParameterSource(id.getValues()).addValue("user", user.userId()));
    for (Map<String, Object> row : before) {
      List<Map<String, Object>> after = jdbc.queryForList(S20_ROW,
          new MapSqlParameterSource("pk", row.get("CUT_BLOCK_OPEN_ADMIN_ID")));
      audit.record("CUT_BLOCK_OPEN_ADMIN", "U", row, after.isEmpty() ? null : after.get(0));
    }
  }

  /**
   * The geometry packages' {@code INIT} + {@code REMOVE}: when a row exists, delete it at the revision
   * just read, with the table's geometry audit (null: no audit trigger); a row count other than 1 is
   * {@code record.modified2}.
   */
  private void geometryRemove(String initSql, String deleteSql, MapSqlParameterSource key, GeoTable audited,
      long keyValue) {
    List<Long> rc = jdbc.queryForList(initSql, key, Long.class);
    if (rc.isEmpty() || rc.get(0) == null) return;
    if (audited != null) geoAudit.beforeDelete(audited, keyValue);
    RevisionCheck.requireOneRow(jdbc.update(deleteSql, new MapSqlParameterSource(key.getValues())
        .addValue("rc", rc.get(0))));
  }

  /** A delete on a table with a legacy audit trigger: rows read first, one {@code record} per row. */
  private List<Map<String, Object>> auditedDelete(String table, String selectSql, String deleteSql,
      MapSqlParameterSource p) {
    List<Map<String, Object>> rows = jdbc.queryForList(selectSql, p);
    jdbc.update(deleteSql, p);
    for (Map<String, Object> row : rows) {
      audit.record(table, "D", row, null);
    }
    return rows;
  }

  private static List<String> keysOf(List<Map<String, Object>> rows) {
    return rows.stream().map(r -> (String) r.get("OBJECT_KEY")).toList();
  }

  private long count(String sql, MapSqlParameterSource p) {
    Long n = jdbc.queryForObject(sql, p, Long.class);
    return n == null ? 0 : n;
  }
}
