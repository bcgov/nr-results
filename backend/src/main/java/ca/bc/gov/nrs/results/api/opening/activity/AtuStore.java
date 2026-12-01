package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code RESULTS_ATU.add / change / remove} (nr-mof-db {@code PACKAGE_BODIES/V9.00850__RESULTS_ATU.sql} 2447-2803;
 * docs/legacy/plsql-catalog.md "RESULTS_ATU"), with the post-save effects they triggered:
 * {@link AtuPostSave}, {@code RESULTS_MILESTONES.UPDATE_OPENING_MILESTONES} ({@link MilestoneRecalc}) and, on
 * remove, {@code RESULTS_CUT_BLOCK_OPEN_ADMIN.RECONCILE} ({@link CboaMaintenance#reconcile}). Also
 * {@code RESULTS_PLANTING_RSLT.post_update_processing} ({@link #refreshActualPlanted}), the plant-stock side's
 * re-entry into {@code change}.
 *
 * <p>Contract (docs/activities.md): call inside the caller's {@code @Transactional} write, after the opening write
 * fence, the screen's status locks and the audit event ({@link AtuAudit}); call {@link AtuValidator#validate}
 * first and do not save when it returns violations. Every row change is recorded with
 * {@link AuditService#record} (the trigger gates decide whether a detail is written).
 *
 * <p>Register R7: a stale or missing revision always throws {@code record.modified2} and rolls back (legacy
 * change appended it and carried on; legacy remove checked a row count that belonged to another statement).
 */
@Component
public class AtuStore {

  private final NamedParameterJdbcTemplate jdbc;
  private final AtuDao dao;
  private final AtuProjects projects;
  private final AtuPostSave postSave;
  private final MilestoneRecalc milestones;
  private final CboaMaintenance cboa;
  private final AuditService audit;
  private final GeoAudit geoAudit;

  public AtuStore(NamedParameterJdbcTemplate jdbc, AtuDao dao, AtuProjects projects, AtuPostSave postSave,
      MilestoneRecalc milestones, CboaMaintenance cboa, AuditService audit, GeoAudit geoAudit) {
    this.jdbc = jdbc;
    this.dao = dao;
    this.projects = projects;
    this.postSave = postSave;
    this.milestones = milestones;
    this.cboa = cboa;
    this.audit = audit;
    this.geoAudit = geoAudit;
  }

  /** {@code RESULTS_ATU.add}: inserts the draft and returns the new id (also set on the draft). */
  @Transactional(propagation = Propagation.MANDATORY)
  public long add(AtuDraft d, UserContext user) {
    return add(d, user, null);
  }

  /**
   * {@code RESULTS_ATU.add(p_activity_treatment_unit_id)}: with a pre-generated key (ESF submissions), else
   * {@code atu_seq.NEXTVAL}. Steps in legacy order:
   * <ol>
   *   <li>{@code reconcile_planned_vs_actual}; {@code get_previous} when still empty.</li>
   *   <li>Unit of measure defaulted from the base / pa technique / pa method xref when NULL.</li>
   *   <li>Planned activity without a planned cost: {@code ROUND(estimated_unit_cost * planned amount, 0)}.</li>
   *   <li>Project business key to {@code SILVICULTURE_PROJECT_ID}; next project unit when a project has none;
   *       no project clears the unit.</li>
   *   <li>{@code ACTIVITY_TU_SEQ_NO} = MAX+1 for the opening when not given.</li>
   *   <li>INSERT (revision count as set by the caller, every legacy caller set 1; 1 when unset).</li>
   *   <li>{@link AtuPostSave}, then {@code UPDATE_OPENING_MILESTONES(opening, user, 'Y')}.</li>
   * </ol>
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public long add(AtuDraft d, UserContext user, Long presetId) {
    d.reconcilePlannedVsActual();
    loadPrevious(d);
    if (d.value(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE) == null) {
      d.setColumn(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, dao.unitOfMeasure(d.silvBaseCode(),
          (String) d.pa(AtuPa.TECHNIQUE_CODE), (String) d.pa(AtuPa.METHOD_CODE)));
    }
    if (d.isPlanned() && d.value(AtuColumn.PLANNED_TREATMENT_COST) == null) {
      d.setColumn(AtuColumn.PLANNED_TREATMENT_COST, plannedTreatmentCost(d.silvBaseCode(),
          (String) d.value(AtuColumn.PLAN_SILV_TECHNIQUE_CODE), (String) d.value(AtuColumn.PLAN_SILV_METHOD_CODE),
          (BigDecimal) d.value(AtuColumn.PLANNED_TREATMENT_AMOUNT)));
    }
    assignProject(d);
    if (d.activityTuSeqNo() == null) d.activityTuSeqNo(dao.nextSeqNo(d.openingId()));
    long id = presetId != null ? presetId : dao.nextId();
    long rc = d.revisionCount() == null ? 1L : d.revisionCount();
    dao.insert(id, d.activityTuSeqNo(), d, rc, user);
    d.activityTreatmentUnitId(id);
    d.revisionCount(rc);
    audit.record("ACTIVITY_TREATMENT_UNIT", "I", null, dao.row(id));

    List<RuleViolation> errors = new ArrayList<>(postSave.run(d, user));
    if (d.openingId() != null) milestones.updateOpeningMilestones(d.openingId(), user);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
    return id;
  }

  /**
   * {@code RESULTS_ATU.change}: {@code get_previous}, {@code reconcile_planned_vs_actual}, project key / unit as
   * {@link #add}, then {@code UPDATE ... SET <only the set columns>, update_userid, update_timestamp = SYSDATE,
   * revision_count + 1 WHERE id AND revision_count = <draft revision>}, then {@link AtuPostSave} and, when the
   * opening id is known, {@code UPDATE_OPENING_MILESTONES}. The draft's revision becomes the new one.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void change(AtuDraft d, UserContext user) {
    Long id = d.activityTreatmentUnitId();
    if (id == null || d.revisionCount() == null) {
      // WHERE id = NULL / revision_count = NULL matches nothing.
      throw new BusinessRuleException(RevisionCheck.modified2());
    }
    Map<String, Object> before = dao.lockRow(id);
    if (d.previous() == null) d.previous(AtuRecord.fromRow(before));
    d.reconcilePlannedVsActual();
    assignProject(d);

    LockedWrite w = LockedWrite.update(AtuDao.TABLE);
    for (AtuColumn c : d.setColumns()) w.set(c.sqlName(), AtuDao.bind(d.value(c)));
    w.where("activity_treatment_unit_id", id).revision(d.revisionCount()).by(user).execute(jdbc);
    d.revisionCount(d.revisionCount() + 1);
    audit.record("ACTIVITY_TREATMENT_UNIT", "U", before, dao.row(id));

    List<RuleViolation> errors = new ArrayList<>(postSave.run(d, user));
    if (d.openingId() != null) milestones.updateOpeningMilestones(d.openingId(), user);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
  }

  /**
   * {@code RESULTS_ATU.remove}: the activity and its children, in legacy order: all plant stock, the geometry
   * ({@code results_activity_tu_geometry.init / remove} at the revision just read, with the
   * {@code RESULTS_ATUG_AR_IUD_TRG} geometry audit, {@link GeoAudit}), the map image, the comment
   * links ({@code RESULTS_SILVICULTURE_COMMENT.remove_all}: the comments themselves are orphaned, R47), the ATU at
   * the draft's revision, then {@code UPDATE_OPENING_MILESTONES} and the CBOA disturbance roll-up
   * ({@code RECONCILE(opening, NULL)}).
   *
   * <p>Call {@link AtuValidator#validateRemove} first. Does not start or switch the audit event: the 315/316/317
   * callers inserted their DEL event after this ({@link AtuAudit#deleteEvent}).
   *
   * @return object-storage keys of the deleted map images, to delete after commit (T5)
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public List<String> remove(AtuDraft d, UserContext user) {
    Long id = d.activityTreatmentUnitId();
    if (id == null || d.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    d.reconcilePlannedVsActual();
    Map<String, Object> before = dao.lockRow(id);

    List<Map<String, Object>> planting = dao.plantingRows(id);
    dao.deletePlanting(id);
    for (Map<String, Object> row : planting) audit.record("PLANTING_RSLT", "D", row, null);

    // Legacy appended the geometry package's record.modified2 and carried on; R7: it rolls back.
    Long geometryRevision = dao.geometryRevision(id);
    if (geometryRevision != null) {
      geoAudit.beforeDelete(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, id);
      RevisionCheck.requireOneRow(dao.deleteGeometry(id, geometryRevision));
    }

    List<Map<String, Object>> images = dao.mapImageRows(id);
    dao.deleteMapImage(id);
    List<String> keys = new ArrayList<>();
    for (Map<String, Object> row : images) {
      audit.record("ACTIVITY_TU_MAP_IMAGE", "D", row, null);
      Object key = row.get("OBJECT_KEY");
      if (key != null && !key.toString().isBlank()) keys.add(key.toString());
    }

    dao.removeAllComments(id);

    LockedWrite.delete(AtuDao.TABLE).where("activity_treatment_unit_id", id).revision(d.revisionCount())
        .execute(jdbc);
    audit.record("ACTIVITY_TREATMENT_UNIT", "D", before, null);

    Object opening = before.get("OPENING_ID");
    if (opening != null) {
      long openingId = ((Number) opening).longValue();
      milestones.updateOpeningMilestones(openingId, user);
      cboa.reconcile(openingId, null, user);
    }
    return keys;
  }

  /**
   * {@code RESULTS_PLANTING_RSLT.post_update_processing} (V9.00874 body 797-850): after a plant stock insert,
   * update or delete, an actual activity gets {@code ACT_PLANTED_NO} = the actual stock total through
   * {@link #change} (current revision, so it always matches; post-save and milestones run again).
   *
   * @param plantingResultsInd the changed plant stock row's {@code RESULTS_IND}: legacy's first overload ran only
   *     when it was {@code 'Y'} or NULL; pass null for the second overload ({@code remove_plant_stock_for_atu})
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void refreshActualPlanted(long atuId, String plantingResultsInd, UserContext user) {
    if (plantingResultsInd != null && !"Y".equals(plantingResultsInd)) return;
    Map<String, Object> row = dao.row(atuId);
    if (row == null) return;
    AtuRecord r = AtuRecord.fromRow(row);
    if (!"Y".equals(r.resultsInd())) return;
    AtuDraft d = AtuDraft.of(r);
    d.set(AtuColumn.ACT_PLANTED_NO, dao.actualNumberPlanted(atuId));
    change(d, user);
  }

  // ── shared steps ──────────────────────────────────────────────────────

  /** {@code get_previous} when {@code r_previous} is still empty. */
  private void loadPrevious(AtuDraft d) {
    if (d.previous() == null && d.activityTreatmentUnitId() != null) {
      Map<String, Object> row = dao.row(d.activityTreatmentUnitId());
      if (row != null) d.previous(AtuRecord.fromRow(row));
    }
  }

  /** add / change steps 4-5: project business key, then the project unit. */
  private void assignProject(AtuDraft d) {
    if (d.projectId() != null) d.setColumn(AtuColumn.SILVICULTURE_PROJECT_ID, projects.keyOf(d.projectId()));
    Long project = (Long) d.value(AtuColumn.SILVICULTURE_PROJECT_ID);
    if (project != null) {
      if (d.value(AtuColumn.PROJECT_UNIT_ID) == null) {
        d.setColumn(AtuColumn.PROJECT_UNIT_ID, projects.nextProjectUnitId(project));
      }
    } else {
      d.setColumn(AtuColumn.PROJECT_UNIT_ID, null);
    }
  }

  /**
   * {@code get_planned_treatment_cost(base, tech, method, amount)} (V9.00850 561-583):
   * {@code ROUND(estimated_unit_cost * amount, 0)}; NULL when either is NULL.
   */
  BigDecimal plannedTreatmentCost(String base, String technique, String method, BigDecimal amount) {
    BigDecimal unitCost = dao.estimatedUnitCost(base, technique, method);
    if (unitCost == null || amount == null) return null;
    // Oracle ROUND(n, 0): half away from zero.
    return unitCost.multiply(amount).setScale(0, RoundingMode.HALF_UP);
  }
}
