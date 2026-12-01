package ca.bc.gov.nrs.results.api.opening.milestone;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditDetail;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_MILESTONES.UPDATE_OPENING_MILESTONES(opening, user, p_update_cutblock_ind, err)} (PT#34409) with
 * {@code RECONCILE_SU_MILESTONES}, {@code CALCULATE_DATA} and {@code UPDATE_CUTBLOCK_STATUS} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00869__RESULTS_MILESTONES.sql} lines 421-570, 746-876, 1653-1744;
 * docs/legacy/plsql-catalog.md "RESULTS_MILESTONES").
 *
 * <p>Shared by every legacy caller of UPDATE_OPENING_MILESTONES: RESULTS_DELETE_OPENING step 6
 * ({@code opening.delete.DeleteMilestoneRecalc}), and {@code RESULTS_ATU.add / change / remove}
 * ({@code opening.activity.AtuStore}). {@code UPDATE_CUTBLOCK_STATUS} is also called directly by
 * {@code RESULTS_316_DISTURB_RSLTS.save} when the disturbance is completed. CALCULATE_DATA is
 * {@link MilestoneDates}.
 *
 * <p>Runs inside the caller's transaction, under whatever audit event is current: the STOCKING_MILESTONE
 * updates are recorded through {@link AuditService#record} (the trigger gate decides), the cut block status
 * change is an explicit detail written only when an event is active (legacy
 * {@code results_globals.get_results_audit_event_id IS NOT NULL}).
 *
 * <p>Register R7: a milestone row count other than 1 throws the keyed
 * {@code record.modified:RESULTS_MILESTONES,UPDATE_SU_MILESTONE,STOCKING_MILESTONE} (legacy appended it and the
 * Java layer rolled back).
 */
@Component
public class MilestoneRecalc {

  public static final String SSU_IDS =
      "SELECT stocking_standard_unit_id FROM the.stocking_standard_unit WHERE opening_id = :id"
          + " ORDER BY stocking_standard_unit_id";
  public static final String MILESTONES_FOR_UPDATE =
      "SELECT * FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu FOR UPDATE";
  public static final String UPDATE_MILESTONE =
      "UPDATE the.stocking_milestone SET early_offset_years = :early, late_offset_years = :late,"
          + " due_early_date = :dueEarly, due_late_date = :dueLate, update_userid = :user,"
          + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
          + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type";
  public static final String MILESTONE_ROW =
      "SELECT * FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
          + " AND silv_milestone_type_code = :type";
  public static final String CUT_BLOCKS =
      "SELECT cb.cb_skey, cb.block_status_st, cboa.cut_block_open_admin_id"
          + " FROM the.cut_block cb, the.cut_block_open_admin cboa"
          + " WHERE cboa.opening_id = :id AND cboa.cb_skey = cb.cb_skey";
  public static final String DISTURBANCES =
      "SELECT COUNT('X') count_disturb, COUNT(DECODE(atu.disturbance_completed_ind, 'Y', 1, NULL))"
          + " count_disturb_completed"
          + " FROM the.activity_treatment_unit atu, the.cut_block_open_admin cboa"
          + " WHERE cboa.cut_block_open_admin_id = :cboa"
          + " AND atu.cut_block_open_admin_id = cboa.cut_block_open_admin_id"
          + " AND atu.opening_id = cboa.opening_id AND atu.silv_base_code = 'DN'";
  public static final String PH_MILESTONES =
      "SELECT COUNT('X') ph_count, COUNT(sm.declared_date) ph_declared_count"
          + " FROM the.stocking_milestone sm, the.stocking_standard_unit ssu"
          + " WHERE ssu.opening_id = :id AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id"
          + " AND sm.silv_milestone_type_code = 'PH'";
  public static final String UPDATE_CUT_BLOCK =
      "UPDATE the.cut_block SET block_status_st = :status, block_status_date = SYSDATE,"
          + " revision_count = revision_count + 1, update_timestamp = SYSDATE, update_userid = :user"
          + " WHERE cb_skey = :skey";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public MilestoneRecalc(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /**
   * {@code UPDATE_OPENING_MILESTONES(p_opening_id, user, 'Y')}: per SU, reconcile then cut block status
   * (every legacy caller passes {@code 'Y'}).
   */
  public void updateOpeningMilestones(long openingId, UserContext user) {
    List<Long> ssus = jdbc.queryForList(SSU_IDS, new MapSqlParameterSource("id", openingId), Long.class);
    for (Long ssu : ssus) {
      reconcileSuMilestones(openingId, ssu, user);
      // Legacy calls it once per SU (idempotent after the first).
      updateCutblockStatus(openingId, user);
    }
  }

  /** {@code RECONCILE_SU_MILESTONES}: rewrites every milestone of the SU with recalculated due dates. */
  public void reconcileSuMilestones(long openingId, long ssu, UserContext user) {
    List<Map<String, Object>> rows =
        jdbc.queryForList(MILESTONES_FOR_UPDATE, new MapSqlParameterSource("ssu", ssu));
    for (Map<String, Object> before : rows) {
      String type = (String) before.get("SILV_MILESTONE_TYPE_CODE");
      Object early = before.get("EARLY_OFFSET_YEARS");
      Object late = before.get("LATE_OFFSET_YEARS");
      LocalDate[] due = calculateData(openingId, type, toInteger(early), toInteger(late));
      MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssu)
          .addValue("type", type)
          .addValue("early", early)
          .addValue("late", late)
          .addValue("dueEarly", due[0] == null ? null : java.sql.Date.valueOf(due[0]))
          .addValue("dueLate", due[1] == null ? null : java.sql.Date.valueOf(due[1]))
          .addValue("user", user.userId());
      RevisionCheck.requireOneRow(jdbc.update(UPDATE_MILESTONE, p),
          RevisionCheck.modified("RESULTS_MILESTONES", "UPDATE_SU_MILESTONE", "STOCKING_MILESTONE"));
      List<Map<String, Object>> after = jdbc.queryForList(MILESTONE_ROW, p);
      audit.record("STOCKING_MILESTONE", "U", before, after.isEmpty() ? null : after.get(0));
    }
  }

  /**
   * {@code CALCULATE_DATA}: {due early, due late}. The anchor date comes from the category's compliance
   * date rule (first {@code RESULTS_OPEN_CTGRY_MLSTNE_XRF} row); PH has none, RG only a late date.
   */
  public LocalDate[] calculateData(long openingId, String type, Integer earlyYears, Integer lateYears) {
    MilestoneDates.Due due =
        MilestoneDates.due(type, MilestoneDates.anchorDate(jdbc, openingId, type), earlyYears, lateYears);
    return new LocalDate[] {due.early(), due.late()};
  }

  /** {@code UPDATE_CUTBLOCK_STATUS}: HB / LC / S rules on each cut block of the opening. */
  public void updateCutblockStatus(long openingId, UserContext user) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId);
    for (Map<String, Object> cb : jdbc.queryForList(CUT_BLOCKS, id)) {
      String old = (String) cb.get("BLOCK_STATUS_ST");
      Map<String, Object> d = jdbc.queryForList(DISTURBANCES,
          new MapSqlParameterSource("cboa", cb.get("CUT_BLOCK_OPEN_ADMIN_ID"))).get(0);
      long disturb = ((Number) d.get("COUNT_DISTURB")).longValue();
      long completed = ((Number) d.get("COUNT_DISTURB_COMPLETED")).longValue();
      String status = null;
      // A NULL status fails every NOT IN / != test (Oracle three-valued logic).
      if (old != null && !Set.of("HB", "LC", "S").contains(old) && disturb >= 1 && old.startsWith("P")) {
        status = "HB";
      }
      if (old != null && !Set.of("S", "LC").contains(old) && completed >= 1) {
        status = "LC";
      }
      if (old != null && !"S".equals(old)) {
        Map<String, Object> ph = jdbc.queryForList(PH_MILESTONES, id).get(0);
        long phCount = ((Number) ph.get("PH_COUNT")).longValue();
        long phDeclared = ((Number) ph.get("PH_DECLARED_COUNT")).longValue();
        if (phCount != 0 && phCount == phDeclared) status = "S";
      }
      // IF NVL(old,'~') != v: a NULL v compares as unknown, so nothing is written.
      if (status != null && !status.equals(old == null ? "~" : old)) {
        jdbc.update(UPDATE_CUT_BLOCK, new MapSqlParameterSource("status", status)
            .addValue("user", user.userId())
            .addValue("skey", cb.get("CB_SKEY")));
        AuditContext ctx = audit.current();
        if (ctx != null) {
          audit.insertDetail(ctx, new AuditDetail("CUT_BLOCK", "BLOCK_STATUS_ST", "Cut Block Status", old, status));
        }
      }
    }
  }

  private static Integer toInteger(Object v) {
    return v == null ? null : ((Number) v).intValue();
  }
}
