package ca.bc.gov.nrs.results.api.opening.delete;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDates;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_MILESTONES.UPDATE_OPENING_MILESTONES(opening, user, 'Y', err)} as RESULTS_DELETE_OPENING
 * step 6 calls it (PT#34409). The routine itself (with {@code RECONCILE_SU_MILESTONES}, {@code CALCULATE_DATA}
 * and {@code UPDATE_CUTBLOCK_STATUS}) is the shared {@link MilestoneRecalc}; this class keeps the delete's
 * entry points and SQL names.
 *
 * <p>Scoped to the delete: it runs after the planned activities are gone, and the milestone rows it
 * rewrites are deleted a few steps later, so its lasting effects are the audit details of the milestone
 * updates (under the DEL event) and a possible {@code CUT_BLOCK.BLOCK_STATUS_ST} change (FTA table, kept
 * after the opening is gone).
 */
@Component
public class DeleteMilestoneRecalc {

  static final String SSU_IDS = MilestoneRecalc.SSU_IDS;
  static final String MILESTONES_FOR_UPDATE = MilestoneRecalc.MILESTONES_FOR_UPDATE;
  static final String UPDATE_MILESTONE = MilestoneRecalc.UPDATE_MILESTONE;
  static final String MILESTONE_ROW = MilestoneRecalc.MILESTONE_ROW;
  // CALCULATE_DATA's queries: the shared opening.milestone.MilestoneDates ones.
  static final String OPEN_CATEGORY = MilestoneDates.OPEN_CATEGORY;
  static final String DATE_RULE = MilestoneDates.DATE_RULE;
  static final String ANCHOR_HARVEST = MilestoneDates.ANCHOR_HARVEST;
  static final String ANCHOR_HARVEST_NR = MilestoneDates.ANCHOR_HARVEST_NR;
  static final String ANCHOR_APPROVE = MilestoneDates.ANCHOR_APPROVE;
  static final String ANCHOR_NON_SU = MilestoneDates.ANCHOR_NON_SU;
  static final String CUT_BLOCKS = MilestoneRecalc.CUT_BLOCKS;
  static final String DISTURBANCES = MilestoneRecalc.DISTURBANCES;
  static final String PH_MILESTONES = MilestoneRecalc.PH_MILESTONES;
  static final String UPDATE_CUT_BLOCK = MilestoneRecalc.UPDATE_CUT_BLOCK;

  private final MilestoneRecalc recalc;

  public DeleteMilestoneRecalc(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.recalc = new MilestoneRecalc(jdbc, audit);
  }

  /** {@code UPDATE_OPENING_MILESTONES(p_opening_id, user, 'Y')}: per SU, reconcile then cut block status. */
  public void updateOpeningMilestones(long openingId, UserContext user) {
    recalc.updateOpeningMilestones(openingId, user);
  }

  /** {@code RECONCILE_SU_MILESTONES}: rewrites every milestone of the SU with recalculated due dates. */
  void reconcileSuMilestones(long openingId, long ssu, UserContext user) {
    recalc.reconcileSuMilestones(openingId, ssu, user);
  }

  /** {@code CALCULATE_DATA}: {due early, due late}. */
  LocalDate[] calculateData(long openingId, String type, Integer earlyYears, Integer lateYears) {
    return recalc.calculateData(openingId, type, earlyYears, lateYears);
  }

  /** {@code UPDATE_CUTBLOCK_STATUS}: HB / LC / S rules on each cut block of the opening. */
  void updateCutblockStatus(long openingId, UserContext user) {
    recalc.updateCutblockStatus(openingId, user);
  }

  /** Oracle {@code ADD_MONTHS(d, years * 12)} ({@link MilestoneDates#addYears}); NULL years give NULL. */
  static LocalDate addMonths(LocalDate anchor, Integer years) {
    return MilestoneDates.addYears(anchor, years);
  }
}
