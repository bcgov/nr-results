package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Dao;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Dao;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.AtuInfo;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_PROCESS_XML.PROCESS_DISTURBANCE} (PX 2325-2631) and {@code PROCESS_SILVICULTURE} (PX 2649-3008),
 * docs/legacy/esf-submissions.md §9 C.6. Disturbances are written with direct SQL as legacy did (audited like the
 * ATU trigger); activities go through the RESULTS_ATU core ({@link AtuStore#add} with the pre-generated id /
 * {@link AtuStore#change}); planting is delete / insert through the {@code RESULTS_PLANTING_RSLT} steps
 * ({@code validate_planted_no_beyond_lmt}, {@code validate_trees_tolerance}, {@code add} +
 * {@code post_update_processing}); the ATU geometry is upserted ({@code RESULTS_ACTIVITY_TU_GEOMETRY}) with the
 * {@code RESULTS_ATUG_AR_IUD_TRG} audit ({@link GeoAudit}), even for spatial-only rows.
 *
 * <p>Errors: like the package handlers, the first failure ends the procedure (the rest of its rows are not written)
 * and becomes one {@link XmlMessage.Kind#PROCESSING} literal; the opening is rolled back by the orchestrator. A
 * database error that is not a duplicate key or a stale row is rethrown (recoverable infrastructure error).
 */
@Component
public class XmlActivityProcessor {

  static final String PROC_DISTURBANCE = "RESULTS_PROCESS_XML.PROCESS_DISTURBANCE";
  static final String PROC_SILVICULTURE = "RESULTS_PROCESS_XML.PROCESS_SILVICULTURE";
  static final String NOT_IN_TOLERANCE = "Total trees reported exceeds density tolerance limit.";
  static final String BEYOND_LIMIT = "The Beyond Transfer Limit can not be greater than the Numbers of Trees Planted.";
  static final String PLANTING_TABLE = "PLANTING_RSLT";

  private final XmlActivityDao dao;
  private final XmlActivityValidator validator;
  private final AtuStore store;
  private final AtuReader reader;
  private final Dist316Dao distDao;
  private final Act317Dao plantDao;
  private final CboaMaintenance cboa;
  private final AuditService audit;
  private final GeoAudit geoAudit;

  public XmlActivityProcessor(XmlActivityDao dao, XmlActivityValidator validator, AtuStore store, AtuReader reader,
      Dist316Dao distDao, Act317Dao plantDao, CboaMaintenance cboa, AuditService audit, GeoAudit geoAudit) {
    this.dao = dao;
    this.validator = validator;
    this.store = store;
    this.reader = reader;
    this.distDao = distDao;
    this.plantDao = plantDao;
    this.cboa = cboa;
    this.audit = audit;
    this.geoAudit = geoAudit;
  }

  /** A failure that ends the procedure with the package's message (legacy {@code RAISE} to its handler). */
  static final class Abort extends RuntimeException {
    final String text;

    Abort(String text) {
      super(text, null, false, false);
      this.text = text;
    }
  }

  // ── PROCESS_DISTURBANCE ──

  /** {@code process_disturbance(opening, submitter)}. */
  void processDisturbances(XmlOpeningWork w, List<SilvicRow> silvic, UserContext user) {
    String table = "DISTURBANCE_RESULT";
    try {
      boolean processed = false;
      for (SilvicRow r : XmlActivityValidator.byAtuId(silvic)) {
        if (r.silviculture() || !"DN".equals(r.silvBaseCode())) continue;
        if (!validator.disturbanceSpatialOnly(silvic, r.activityTreatmentUnitId())) {
          processed = true;
          w.processedSilvOrDisturbance = true;
          String resultsInd = "I".equals(r.actionCode()) && r.resultsInd() == null ? "Y" : nvlTrimY(r.resultsInd());
          BigDecimal gross = r.treatmentAmount() != null ? r.treatmentAmount() : r.geometryArea();
          if ("I".equals(r.actionCode())) {
            event(r, "Creating Disturbance Activity: Activity Id = " + text(r.activityTreatmentUnitId()));
            table = "ACTIVITY_TREATMENT_UNIT";
            long seqNo = dao.nextSeqNo(r.openingId());
            table = "SILV_ACTIVITY_XREF";
            List<String> uom = dao.disturbanceMeasurementCodes(r.silvSystemCode());
            if (uom.isEmpty()) throw new Abort(noDataFound(table, PROC_DISTURBANCE));
            if (uom.size() > 1) throw new Abort(tooManyRows(table, PROC_DISTURBANCE));
            LocalDate completion = "Y".equals(resultsInd) ? r.atuCompletionDate() : null;
            LocalDate planned = "Y".equals(resultsInd) ? null : r.atuCompletionDate();
            Long cboaId = distDao.cboaId(r.openingId(), r.forestFileId(), cp(r), r.cutBlockId());
            table = "ACTIVITY_TREATMENT_UNIT";
            dao.insertDisturbance(r, seqNo, gross, resultsInd, planned, completion, uom.get(0), cboaId, user.userId());
            audit.record("ACTIVITY_TREATMENT_UNIT", "I", null, dao.row(r.activityTreatmentUnitId()));
          } else if ("U".equals(r.actionCode())) {
            Long cboaId = distDao.cboaId(r.openingId(), r.forestFileId(), cp(r), r.cutBlockId());
            event(r, "Updating Disturbance Activity: Activity Id = " + text(r.activityTreatmentUnitId()));
            table = "ACTIVITY_TREATMENT_UNIT";
            Map<String, Object> before = dao.lockRow(r.activityTreatmentUnitId());
            Long revision = before == null ? null : longOrNull(before.get("REVISION_COUNT"));
            if (dao.updateDisturbance(r, gross, cboaId, revision, user.userId()) < 1) {
              throw new Abort("The record in table " + table + " has been previously modified by another user.");
            }
            audit.record("ACTIVITY_TREATMENT_UNIT", "U", before, dao.row(r.activityTreatmentUnitId()));
          }
        }
        if (r.spatialPresent()) {
          table = "ACTIVITY_TREATMENT_GEOMETRY";
          geometry(r, user);
        }
      }
      // CBOA disturbance roll-up; its error string was ignored by the caller.
      if (processed) {
        try {
          cboa.reconcile(XmlActivityAccumulator.openingId(w), null, user);
        } catch (BusinessRuleException ignored) {
          // results_cut_block_open_admin.reconcile's p_error_message was never read (PX 2598-2603).
        }
      }
    } catch (Abort a) {
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, a.text));
    } catch (BusinessRuleException e) {
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, XmlActivityErrors.legacyText(e)));
    } catch (DuplicateKeyException e) {
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, duplicate(table, PROC_DISTURBANCE)));
    }
  }

  // ── PROCESS_SILVICULTURE ──

  /** {@code process_silviculture}: the activities, then their planting stock. */
  void processSilviculture(XmlOpeningWork w, List<SilvicRow> silvic, List<PlantRow> plants, UserContext user) {
    String table = "RESULTS_ACCUMU_SILVIC_TEMP";
    try {
      String description = null; // v_audit_description survives the loop
      for (SilvicRow r : XmlActivityValidator.byAtuId(silvic)) {
        if (!r.silviculture()) continue;
        w.processedSilvOrDisturbance = true;
        boolean spatialOnly = validator.silvActivitySpatialOnly(silvic, r.activityTreatmentUnitId());
        if (!spatialOnly) {
          String quotedBase = ", Activity Base = '" + text(r.silvBaseCode()) + "'";
          if ("I".equals(r.actionCode())) {
            description = "Inserting Activity: Activity Id = " + text(r.activityTreatmentUnitId()) + quotedBase;
          } else if ("U".equals(r.actionCode())) {
            description = "Updating Activity: Activity Id = " + text(r.activityTreatmentUnitId()) + quotedBase;
          }
          event(r, description);
          if ("I".equals(r.actionCode())) audit.stop(); // results_globals.set_auditing_enabled_ind('N')
          table = "ACTIVITY_TREATMENT_UNIT";
          writeActivity(r, user);
        }
        if (r.spatialPresent()) geometry(r, user);
      }
      table = PLANTING_TABLE;
      planting(silvic, plants, user);
    } catch (Abort a) {
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, a.text));
    } catch (BusinessRuleException e) {
      // results_atu.error_raised / post_update_processing: the package's error string.
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, XmlActivityErrors.legacyText(e)));
    } catch (DuplicateKeyException e) {
      w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, duplicate(table, PROC_SILVICULTURE)));
    }
  }

  /** The {@code results_atu} calls of one activity (PX 2774-2863). */
  void writeActivity(SilvicRow r, UserContext user) {
    String[] objectives = compactObjectives(r.silvObjectiveCode1(), r.silvObjectiveCode2(), r.silvObjectiveCode3());
    Long id = r.activityTreatmentUnitId();
    AtuDraft d = reader.find(id).map(AtuDraft::of).orElseGet(() -> AtuDraft.create().activityTreatmentUnitId(id));
    d.set(AtuColumn.OPENING_ID, r.openingId());
    d.set(AtuColumn.ORG_UNIT_NO, r.adminDistrictNo());
    d.set(AtuColumn.RESULTS_IND, r.resultsInd());
    d.set(AtuColumn.SILV_BASE_CODE, r.silvBaseCode());
    if (r.activityLicenseeId() != null) d.set(AtuColumn.ACTIVITY_LICENSEE_ID, r.activityLicenseeId());
    if (r.fiaProjectId() != null) d.set(AtuColumn.FIA_PROJECT_ID, r.fiaProjectId());
    // treatment_amount: NVL(amount, get_feature_area(geometry, 1)) only when the xref unit is HA.
    BigDecimal amount = r.treatmentAmount();
    if (amount == null && r.geometryArea() != null
        && "HA".equals(dao.unitOfMeasure(r.silvBaseCode(), r.silvTechniqueCode(), r.silvMethodCode()))) {
      amount = r.geometryArea();
    }
    if (amount != null) d.pa(AtuPa.TREATMENT_AMOUNT, amount);
    if (r.atuCompletionDate() != null) d.pa(AtuPa.COMPLETION_DATE, r.atuCompletionDate());
    if (r.silvTechniqueCode() != null) d.pa(AtuPa.TECHNIQUE_CODE, r.silvTechniqueCode());
    if (r.silvMethodCode() != null) d.pa(AtuPa.METHOD_CODE, r.silvMethodCode());
    if (r.silvFundSrceCode() != null) d.pa(AtuPa.FUND_SRCE_CODE, r.silvFundSrceCode());
    if (objectives[0] != null) d.pa(AtuPa.OBJECTIVE_CODE_1, objectives[0]);
    if (objectives[1] != null) d.pa(AtuPa.OBJECTIVE_CODE_2, objectives[1]);
    if (objectives[2] != null) d.pa(AtuPa.OBJECTIVE_CODE_3, objectives[2]);
    if (r.plannedTreatmentCost() != null) d.pa(AtuPa.TREATMENT_COST, r.plannedTreatmentCost());
    d.set(AtuColumn.RESULTS_SUBMISSION_ID, r.resultsSubmissionId());
    if ("I".equals(r.actionCode())) {
      d.revisionCount(1L);
      store.add(d, user, id);
    } else if ("U".equals(r.actionCode())) {
      // set_revision_count(activity_rec.revision_count): the ATU's current revision, as loaded by of(record).
      store.change(d, user);
    }
  }

  /** PX 2774-2806: non-NULL objectives shifted left (only the gap patterns legacy listed). */
  static String[] compactObjectives(String o1, String o2, String o3) {
    if (o1 == null && o2 != null && o3 != null) return new String[] {o2, o3, null};
    if (o1 != null && o2 == null && o3 != null) return new String[] {o1, o3, null};
    if (o1 == null && o2 == null && o3 != null) return new String[] {o3, null, null};
    if (o1 == null && o2 != null && o3 == null) return new String[] {o2, null, null};
    return new String[] {o1, o2, o3};
  }

  /** Planting (PX 2904-2965): per activity with stock, delete (update) then insert each row. */
  void planting(List<SilvicRow> silvic, List<PlantRow> plants, UserContext user) {
    Map<Long, SilvicRow> activities = new LinkedHashMap<>();
    for (SilvicRow r : XmlActivityValidator.byAtuId(silvic)) {
      if (!r.silviculture() || r.activityTreatmentUnitId() == null) continue;
      long atu = r.activityTreatmentUnitId();
      if (plants.stream().anyMatch(p -> p.activityTreatmentUnitId() == atu)) activities.putIfAbsent(atu, r);
    }
    for (Map.Entry<Long, SilvicRow> e : activities.entrySet()) {
      long atu = e.getKey();
      SilvicRow r = e.getValue();
      // Spatial-only is re-tested now that the activities exist (kept: see docs/xml-submission-activities.md).
      if (validator.silvActivitySpatialOnly(silvic, atu)) continue;
      if ("U".equals(r.actionCode())) {
        // remove_plant_stock_for_atu(atu, results_ind, user): same indicator (all when NULL), then post-update.
        List<Map<String, Object>> deleted = r.resultsInd() == null ? plantDao.deleteAllStock(atu)
            : plantDao.deleteStock(atu, r.resultsInd());
        for (Map<String, Object> row : deleted) audit.record(PLANTING_TABLE, "D", row, null);
        store.refreshActualPlanted(atu, null, user);
      }
      for (PlantRow p : plants) {
        if (p.activityTreatmentUnitId() != atu) continue;
        // validate_planted_no_beyond_lmt: NULL-unsafe compare.
        if (p.plantedNoBeyondXferLimit() != null && p.numberPlanted() != null
            && p.plantedNoBeyondXferLimit().compareTo(p.numberPlanted()) > 0) {
          throw new Abort(BEYOND_LIMIT);
        }
        if (!treesInTolerance(atu, p)) throw new Abort(NOT_IN_TOLERANCE);
        String lot = p.seedlotNumber();
        boolean veg = lot != null && lot.startsWith("V");
        Map<String, Object> row = plantDao.insertStock(new Act317Dao.NewStock(atu, r.resultsInd(),
            p.silvTreeSpeciesCode(), p.numberPlanted(), p.plantedNoBeyondXferLimit(), p.climateBasedSeedXferInd(), null,
            veg ? null : lot, veg ? lot : null, null, null), p.submittedBy());
        audit.record(PLANTING_TABLE, "I", null, row);
        store.refreshActualPlanted(atu, r.resultsInd(), user); // add -> post_update_processing
      }
    }
  }

  /**
   * {@code validate_trees_tolerance}: the SUM's predicates contradict each other, so the total is the row's own
   * number planted; checked only for an actual PL (NAR x 3000) or DS (99999) activity.
   */
  boolean treesInTolerance(long atu, PlantRow p) {
    Long opening = plantDao.openingOfAtu(atu);
    if (opening == null) {
      throw new Abort("An -20001, ORA-20001: Failed to retrieve opening id error has occurred in "
          + PROC_SILVICULTURE + " package/procedure");
    }
    BigDecimal total = p.numberPlanted() == null ? BigDecimal.ZERO : p.numberPlanted();
    AtuInfo a = dao.atu(atu).orElse(null);
    if (a == null || !"Y".equals(a.resultsInd())) return true;
    if ("PL".equals(a.silvBaseCode())) return AtuTolerance.isTreesPlantedInTolerance(plantDao.nar(opening), total);
    if ("DS".equals(a.silvBaseCode())) return total.compareTo(BigDecimal.valueOf(99999)) <= 0;
    return true;
  }

  // ── RESULTS_ACTIVITY_TU_GEOMETRY ──

  /** {@code init(atu)}, the setters, then {@code add} (no row) or {@code change} (at the revision just read). */
  void geometry(SilvicRow r, UserContext user) {
    Long atu = r.activityTreatmentUnitId();
    if (atu == null) return; // results_xml_geometry_temp keyed by a NULL id joins nothing
    Long revision = dao.geometryRevision(atu);
    if (revision == null) {
      dao.insertGeometry(atu, r.geometry(), r.meta(), user.userId());
      geoAudit.inserted(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, atu);
    } else {
      Map<String, Object> before = geoAudit.attributes(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, atu);
      boolean changed = dao.geometryChanged(atu, r.geometry());
      // change: the revision matches (read just now); legacy did not check the error string here.
      dao.updateGeometry(atu, r.geometry(), r.meta(), user.userId(), revision);
      geoAudit.updated(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, atu, before,
          geoAudit.attributes(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, atu), changed);
    }
  }

  // ── helpers ──

  /** {@code results_audit.insert_audit_event(opening, 'ES', description, 'Y', submission id, submitter)}. */
  private void event(SilvicRow r, String description) {
    audit.startEvent(AuditEventRequest.forOpening(r.openingId(), "ES", description, r.submittedBy())
        .withXmlSubmission(r.resultsSubmissionId(), "Y"));
  }

  /** {@code v_cutting_permit_id}: {@code NVL(cp, ' ')} with a licence. */
  private static String cp(SilvicRow r) {
    return r.forestFileId() != null && r.cuttingPermitId() == null ? " " : r.cuttingPermitId();
  }

  private static String nvlTrimY(String s) {
    String t = s == null ? null : s.trim();
    return t == null || t.isEmpty() ? "Y" : t;
  }

  private static String text(Object o) {
    return o == null ? "" : o.toString();
  }

  private static Long longOrNull(Object o) {
    return o == null ? null : ((Number) o).longValue();
  }

  static String noDataFound(String table, String proc) {
    return "No Records Found on table " + table + " in " + proc + " package/procedure";
  }

  static String tooManyRows(String table, String proc) {
    return "Multiple records were found in table " + table + " when expecting an exact fetch by " + proc
        + " package/procedure.";
  }

  static String duplicate(String table, String proc) {
    return "A duplicate key has been detected on table " + table + " in " + proc + " package/procedure";
  }
}
