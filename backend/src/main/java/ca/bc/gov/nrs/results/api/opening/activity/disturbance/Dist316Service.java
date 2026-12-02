package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS316 Disturbance Results: {@code RESULTS_316_DISTURB_RSLTS.MAINLINE} GET / GET_DEFAULTS / SAVE (ADD, CHANGE)
 * / REMOVE (nr-mof-db {@code PACKAGE_BODIES/V9.00811__RESULTS_316_DISTURB_RSLTS.sql}; docs/legacy/plsql-catalog.md
 * "RESULTS_316_DISTURB_RSLTS"; docs/legacy/screens.md A316) with the legacy action and form around it
 * ({@code Results316DisturbRsltsAction}, {@code Results316DisturbRsltsForm}). The ATU writes go through the
 * activities core (docs/activities.md §3-4, "316 SAVE" / "316 REMOVE").
 *
 * <p>Only base {@code DN} activities are served here (legacy reached 316 only through 315 Details of a DN row);
 * any other activity is not found.
 */
@Service
public class Dist316Service {

  static final String DN = "DN";
  /** {@code Results316DisturbRsltsAction} (blank ATU id): the description set before GET_DEFAULTS. */
  static final String NEW_BASE_DESC = "DN - Denudation";
  static final String PKG = "results_316_disturb_rslts";

  private final Dist316Dao dao;
  private final Dist316EditDisturbance edit;
  private final AtuReader reader;
  private final AtuValidator validator;
  private final AtuStore store;
  private final AtuAudit atuAudit;
  private final MilestoneRecalc milestones;
  private final CboaMaintenance cboa;
  private final OpeningWriteSupport writes;
  private final TombstoneService tombstones;
  private final CodeListService codes;
  private final StoredObjects objects;
  private final Clock clock;

  @Autowired
  public Dist316Service(Dist316Dao dao, Dist316EditDisturbance edit, AtuReader reader, AtuValidator validator,
      AtuStore store, AtuAudit atuAudit, MilestoneRecalc milestones, CboaMaintenance cboa,
      OpeningWriteSupport writes, TombstoneService tombstones, CodeListService codes, StoredObjects objects) {
    this(dao, edit, reader, validator, store, atuAudit, milestones, cboa, writes, tombstones, codes, objects,
        Clock.systemDefaultZone());
  }

  Dist316Service(Dist316Dao dao, Dist316EditDisturbance edit, AtuReader reader, AtuValidator validator,
      AtuStore store, AtuAudit atuAudit, MilestoneRecalc milestones, CboaMaintenance cboa,
      OpeningWriteSupport writes, TombstoneService tombstones, CodeListService codes, StoredObjects objects,
      Clock clock) {
    this.dao = dao;
    this.edit = edit;
    this.reader = reader;
    this.validator = validator;
    this.store = store;
    this.atuAudit = atuAudit;
    this.milestones = milestones;
    this.cboa = cboa;
    this.writes = writes;
    this.tombstones = tombstones;
    this.codes = codes;
    this.objects = objects;
    this.clock = clock;
  }

  // ---------------------------------------------------------------- GET

  /**
   * Add Disturbance: GET_DEFAULTS (body 652-664: the prime licence; all three blank when it has no cut block), then
   * GET without an ATU id. Legacy GET also selected the prime row's gross area with NO_DATA_FOUND unhandled, so an
   * opening without a prime tenure failed with a system error; the value is not shown and is not read here.
   */
  @Transactional(readOnly = true)
  public Dist316Screen newDisturbance(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    String[] prime = dao.primeLicence(openingId);
    String file = "";
    String cp = "";
    String block = "";
    if (prime != null && prime[2] != null) {
      file = nvl(prime[0]);
      cp = nvl(prime[1]);
      block = prime[2];
    }
    return new Dist316Screen(null, "", "", NEW_BASE_DESC, "", "", "", "", file, cp, block, "", "", "", "", "", "N",
        "N", "N", null, dao.openingRevision(openingId), reader.disturbanceCount(openingId),
        reader.forestCoverExists(openingId) ? "Y" : "N", false);
  }

  /** GET with an ATU id (body 20-118, 641-650). */
  @Transactional(readOnly = true)
  public Dist316Screen get(long openingId, long atuId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return load(openingId, atuId);
  }

  Dist316Screen load(long openingId, long atuId) {
    Map<String, Object> r = dao.get(openingId, atuId);
    if (r == null || !DN.equals(r.get("SILV_BASE_CODE"))) throw notFound(openingId, atuId);
    String base = (String) r.get("SILV_BASE_CODE");
    String code = str(r, "DISTURBANCE_CODE");
    String amount = number(r.get("TREATMENT_AMOUNT"));
    String start = date(r.get("ATU_START_DATE"));
    String system = str(r, "SILV_SYSTEM_CODE");
    // Results316DisturbRsltsAction.handleGet: found, but code, area, start date and system are all blank.
    boolean notFound = code.isEmpty() && amount.isEmpty() && start.isEmpty() && system.isEmpty();
    String desc = dao.baseDescription(base);
    return new Dist316Screen(atuId, str(r, "ACTIVITY_LICENSEE_ID"), base, base + " - " + nvl(desc),
        str(r, "SILV_TECHNIQUE_CODE"), system, str(r, "SILV_SYSTEM_VARIANT_CODE"), str(r, "SILV_CUT_PHASE_CODE"),
        str(r, "FOREST_FILE_ID"), str(r, "CUTTING_PERMIT_ID"), str(r, "CUT_BLOCK_ID"), start,
        date(r.get("ATU_COMPLETION_DATE")), amount, str(r, "RESULTS_IND"), code, str(r, "DISTURBANCE_COMPLETED_IND"),
        dao.hasCommentLinks(atuId) ? "Y" : "N", reader.mapRenderInd(atuId),
        ((Number) r.get("REVISION_COUNT")).longValue(), dao.openingRevision(openingId),
        reader.disturbanceCount(openingId), reader.forestCoverExists(openingId) ? "Y" : "N", notFound);
  }

  // ---------------------------------------------------------------- SAVE

  /**
   * Save (ADD when {@code atuId} is null, else CHANGE): the form validators, the key-changed test and write fence,
   * the UPD event for an updatable status, {@code edit} ({@code RESULTS_ACTIVITY.edit_disturbance} with the opening's
   * category), ADD / CHANGE through the core, the cut block status when the disturbance is complete, the CBOA
   * disturbance roll-up and the opening revision ({@code UPDATE_AUDIT_INFO}, body 664-698). Returns the re-read
   * disturbance (legacy handleGet after commit).
   *
   * <p>Legacy ran {@code update_cutblock_status} "regardless of errors" (body 437-442) but any error rolled the
   * whole save back, so here every error throws before it.
   */
  @Transactional
  public Dist316Screen save(long openingId, Long atuId, Dist316SaveRequest req, UserContext user) {
    AtuRecord record = atuId == null ? null : dnOnOpening(openingId, atuId);
    // Fields the screen does not show come from the session form, i.e. the stored row (or blank when adding).
    String technique = record == null ? "" : nvl(record.silvTechniqueCode());
    String resultsInd = record == null ? null : record.resultsInd();
    String base = record == null ? DN : record.silvBaseCode();

    LocalDate today = LocalDate.now(clock);
    Dist316Form.Values v = Dist316Form.of(req, technique);
    Dist316Form.Loaded loaded = record == null ? Dist316Form.Loaded.NONE
        : new Dist316Form.Loaded(technique, nvl(record.silvSystemCode()), nvl(record.silvSystemVariantCode()),
            nvl(record.silvCutPhaseCode()), nvl(record.disturbanceCode()));
    Dist316Form.validate(v, loaded, codes::list, today).throwIfAny();

    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    atuAudit.updateEventIfUpdatable(openingId, op.openingStatusCode(), user.userId());

    BigDecimal amount = amount(v.treatmentAmount());
    LocalDate start = blank(v.disturbanceStartDate()) ? null : LegacyValidators.parse(v.disturbanceStartDate());
    LocalDate end = blank(v.atuCompletionDate()) ? null : LegacyValidators.parse(v.atuCompletionDate());
    Dist316Dao.OpeningInfo opening = dao.opening(openingId);
    if (opening == null) throw new BusinessRuleException(RevisionCheck.modified2());

    List<RuleViolation> errors = edit.validate(new Dist316EditDisturbance.Input(atuId, nul(v.activityLicenseeId()),
        amount, openingId, opening.openCategoryCode(), end, resultsInd == null ? "Y" : resultsInd, base,
        nul(v.silvTechniqueCode()), nul(v.drForestFileId()), nul(v.drCuttingPermitId()), nul(v.drCutBlockId()),
        nul(v.disturbanceCode()), start, nul(v.silvSystemCode()), nul(v.silvCutPhaseCode()),
        nul(v.silvSystemVariantCode()), v.disturbanceCompletedInd()), today);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);

    Long cboaId = dao.cboaId(openingId, nul(v.drForestFileId()), nul(v.drCuttingPermitId()), nul(v.drCutBlockId()));
    long id = record == null
        ? add(openingId, opening.orgUnitNo(), base, v, amount, start, end, cboaId, user)
        : change(record, req.revisionCount(), resultsInd, base, v, amount, start, end, cboaId, user);

    if ("Y".equals(v.disturbanceCompletedInd())) milestones.updateCutblockStatus(openingId, user);
    cboa.reconcile(openingId, null, user);
    touchOpening(openingId, req.openingRevisionCount(), user);
    return load(openingId, id);
  }

  /**
   * ADD (body 185-264): {@code init}, {@code results_ind = 'Y'} (the screen's value is ignored), org unit = the
   * opening's (tombstone), the DN fields, {@code atu_start_date}, the CBOA id, revision 1; {@code validate}, then
   * {@code add} (which recalculates the milestones).
   */
  long add(long openingId, Long orgUnitNo, String base, Dist316Form.Values v, BigDecimal amount, LocalDate start,
      LocalDate end, Long cboaId, UserContext user) {
    AtuDraft d = AtuDraft.create()
        .set(AtuColumn.RESULTS_IND, "Y")
        .set(AtuColumn.ORG_UNIT_NO, orgUnitNo)
        .set(AtuColumn.OPENING_ID, openingId)
        .set(AtuColumn.SILV_BASE_CODE, base)
        .pa(AtuPa.TECHNIQUE_CODE, nul(v.silvTechniqueCode()))
        .pa(AtuPa.TREATMENT_AMOUNT, amount)
        .set(AtuColumn.ACTIVITY_LICENSEE_ID, nul(v.activityLicenseeId()))
        .pa(AtuPa.COMPLETION_DATE, end)
        .set(AtuColumn.DISTURBANCE_CODE, nul(v.disturbanceCode()))
        .set(AtuColumn.DISTURBANCE_COMPLETED_IND, v.disturbanceCompletedInd())
        .set(AtuColumn.SILV_SYSTEM_CODE, nul(v.silvSystemCode()))
        .set(AtuColumn.SILV_SYSTEM_VARIANT_CODE, nul(v.silvSystemVariantCode()))
        .set(AtuColumn.SILV_CUT_PHASE_CODE, nul(v.silvCutPhaseCode()))
        .set(AtuColumn.ATU_START_DATE, start)
        .set(AtuColumn.CUT_BLOCK_OPEN_ADMIN_ID, cboaId)
        .revisionCount(1L);
    List<RuleViolation> errors = validator.validate(d);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
    return store.add(d, user);
  }

  /**
   * CHANGE (body 270-335): {@code init(id)}, the screen's revision, the DN fields, {@code results_ind} as the form
   * held it (the stored value), {@code validate} then {@code change}. Legacy ran {@code change} even after
   * validation errors and then appended
   * {@code record.modified:results_316_disturb_rslts,CHANGE,ACTIVITY_TREATMENT_UNIT} to any error; the save was
   * rolled back. Here the validation errors are returned with that keyed message and nothing is written.
   */
  long change(AtuRecord record, Long revisionCount, String resultsInd, String base, Dist316Form.Values v,
      BigDecimal amount, LocalDate start, LocalDate end, Long cboaId, UserContext user) {
    AtuDraft d = AtuDraft.of(record)
        .revisionCount(revisionCount)
        .set(AtuColumn.ACTIVITY_LICENSEE_ID, nul(v.activityLicenseeId()))
        .set(AtuColumn.SILV_BASE_CODE, base)
        .pa(AtuPa.TECHNIQUE_CODE, nul(v.silvTechniqueCode()))
        .pa(AtuPa.COMPLETION_DATE, end)
        .pa(AtuPa.TREATMENT_AMOUNT, amount)
        .set(AtuColumn.RESULTS_IND, resultsInd)
        .set(AtuColumn.SILV_SYSTEM_CODE, nul(v.silvSystemCode()))
        .set(AtuColumn.SILV_SYSTEM_VARIANT_CODE, nul(v.silvSystemVariantCode()))
        .set(AtuColumn.SILV_CUT_PHASE_CODE, nul(v.silvCutPhaseCode()))
        .set(AtuColumn.DISTURBANCE_CODE, nul(v.disturbanceCode()))
        .set(AtuColumn.DISTURBANCE_COMPLETED_IND, v.disturbanceCompletedInd())
        .set(AtuColumn.ATU_START_DATE, start)
        .set(AtuColumn.CUT_BLOCK_OPEN_ADMIN_ID, cboaId);
    List<RuleViolation> errors = validator.validate(d);
    if (!errors.isEmpty()) {
      List<RuleViolation> all = new ArrayList<>(errors);
      all.add(RevisionCheck.modified(PKG, "CHANGE", "ACTIVITY_TREATMENT_UNIT"));
      throw new BusinessRuleException(all);
    }
    store.change(d, user);
    return record.activityTreatmentUnitId();
  }

  // ---------------------------------------------------------------- REMOVE

  /**
   * Delete = MAINLINE('REMOVE') (body 700-722): the UPD event for an updatable status, {@code remove} (init, get,
   * {@code validate_remove}, {@code results_atu.remove}, the DEL event), then
   * {@code UPDATE_OPENING_MILESTONES} <b>again</b> (legacy ran it twice) and {@code UPDATE_AUDIT_INFO}. Map-image
   * objects are deleted after commit (T5).
   */
  @Transactional
  public void remove(long openingId, long atuId, Dist316DeleteRequest req, UserContext user) {
    AtuRecord r = reader.find(atuId).orElseThrow(() -> new BusinessRuleException(RevisionCheck.modified2()));
    if (r.openingId() == null || r.openingId() != openingId || !DN.equals(r.silvBaseCode())) {
      throw notFound(openingId, atuId);
    }
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    atuAudit.updateEventIfUpdatable(openingId, op.openingStatusCode(), user.userId());
    AtuDraft d = AtuDraft.of(r).revisionCount(req.revisionCount());
    List<RuleViolation> errors = validator.validateRemove(d);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
    List<String> keys = store.remove(d, user);
    atuAudit.deleteEvent(r.openingId(), atuId, r.silvBaseCode(), user.userId());
    milestones.updateOpeningMilestones(openingId, user);
    touchOpening(openingId, req.openingRevisionCount(), user);
    keys.forEach(objects::deleteAfterCommit);
  }

  // ---------------------------------------------------------------- helpers

  /** {@code RESULTS_OPENING.UPDATE_AUDIT_INFO}: a missing revision matches no row (keyed record modified). */
  private void touchOpening(long openingId, Long revision, UserContext user) {
    if (revision == null) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING"));
    }
    writes.touchOpening(openingId, revision, user);
  }

  private AtuRecord dnOnOpening(long openingId, long atuId) {
    AtuRecord r = reader.find(atuId).orElseThrow(() -> new BusinessRuleException(RevisionCheck.modified2()));
    if (r.openingId() == null || r.openingId() != openingId || !DN.equals(r.silvBaseCode())) {
      throw notFound(openingId, atuId);
    }
    return r;
  }

  /** {@code TO_NUMBER(p_treatment_amount)}; a value Java's float check accepted but Oracle would not is "numeric". */
  static BigDecimal amount(String v) {
    if (blank(v)) return null;
    try {
      return new BigDecimal(v.trim());
    } catch (NumberFormatException e) {
      throw new BusinessRuleException(
          RuleViolation.fieldError("treatmentAmount", "sil.error.usr.numeric.float.type", Dist316Form.AREA));
    }
  }

  private static EntityNotFoundException notFound(long openingId, long atuId) {
    return new EntityNotFoundException(Dist316Screen.class, "openingId", Long.toString(openingId),
        "activityTreatmentUnitId", Long.toString(atuId));
  }

  static String number(Object v) {
    if (v == null) return "";
    BigDecimal b = v instanceof BigDecimal d ? d : new BigDecimal(v.toString());
    BigDecimal s = b.stripTrailingZeros();
    return (s.scale() < 0 ? s.setScale(0) : s).toPlainString();
  }

  static String date(Object v) {
    if (v == null) return "";
    if (v instanceof Timestamp t) return t.toLocalDateTime().toLocalDate().toString();
    if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
    if (v instanceof LocalDateTime t) return t.toLocalDate().toString();
    if (v instanceof LocalDate d) return d.toString();
    String s = v.toString();
    return s.length() >= 10 ? s.substring(0, 10) : s;
  }

  private static String str(Map<String, Object> r, String col) {
    Object v = r.get(col);
    return v == null ? "" : v.toString();
  }

  private static String nvl(String s) {
    return s == null ? "" : s;
  }

  private static String nul(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }
}
