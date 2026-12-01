package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS531 Copy Regime Activities (legacy action {@code Copy} → {@code RESULTS_531_TRMT_REG_ACT.copy}, V9.00840
 * body 172-270; docs/activities.md §4 "531 COPY"): every activity of the regime becomes a planned activity
 * (ACTIVITY_TREATMENT_UNIT) on the opening, through the shared {@code RESULTS_ATU} core.
 *
 * <p>Audit decision (docs/audit.md, docs/activities.md §3): legacy COPY called no {@code INSERT_AUDIT_EVENT}, so in
 * a fresh session the audit triggers' gates were closed and nothing was audited (a stale pooled session could leak
 * details onto someone else's event, a defect not reproduced). No event is started here: {@link AtuStore#add} still
 * passes every row to {@code AuditService.record}, which writes nothing without an event, exactly as the triggers
 * behaved with auditing off.
 */
@Service
public class Trt531CopyService {

  /** 315 "Copy Regime" was disabled for Retired / Amalgamated openings (Results315ActivitiesForm:262-270). */
  static final Set<String> LOCKED_STATUSES = Set.of("RET", "AMG");

  private final Trt531Dao dao;
  private final AtuDao atuDao;
  private final AtuValidator validator;
  private final AtuStore store;
  private final OpeningWriteSupport writes;
  private final Clock clock;

  @Autowired
  public Trt531CopyService(Trt531Dao dao, AtuDao atuDao, AtuValidator validator, AtuStore store,
      OpeningWriteSupport writes) {
    this(dao, atuDao, validator, store, writes, Clock.systemDefaultZone());
  }

  Trt531CopyService(Trt531Dao dao, AtuDao atuDao, AtuValidator validator, AtuStore store, OpeningWriteSupport writes,
      Clock clock) {
    this.dao = dao;
    this.atuDao = atuDao;
    this.validator = validator;
    this.store = store;
    this.writes = writes;
    this.clock = clock;
  }

  /**
   * Copy, in legacy order: the form chain (TD9 consistency, TD7 format, TD8 range; Struts validate ran first), the
   * opening write template ({@link OpeningWriteSupport#begin}: legacy 531 had no tombstone on screen, so the key
   * check is the opening alone; then {@code USER_CAN_UPDATE_OPENING}, S10/S13), the 315 status lock, then for each
   * regime activity {@code results_atu.init}, the setters, {@code validate} and {@code add} when valid. Errors of
   * all activities accumulate and roll the whole copy back.
   */
  @Transactional
  public Trt531Requests.CopyResult copy(long openingId, Trt531Requests.Copy req, UserContext user) {
    LocalDate today = LocalDate.now(clock);
    new Violations().add(Trt531Rules.copyChain(req.overrideActivationDate(), req.lastRecalculatedDate(), today))
        .throwIfAny();
    if (req.treatmentRegimeId() == null) {
      throw new BusinessRuleException(RuleViolation.error(Trt531Service.NO_RECORD));
    }
    TombstoneKeys keys = TombstoneKeys.ofOpeningId(openingId);
    OpeningWriteContext op = writes.begin(openingId, new TombstoneKeyCheck(openingId, keys, keys), user);
    if (op.openingStatusCode() != null && LOCKED_STATUSES.contains(op.openingStatusCode().trim())) {
      throw new BusinessRuleException(RuleViolation.error(Trt530Access.FORBIDDEN));
    }
    Trt531Dao.Header regime = dao.header(req.treatmentRegimeId());
    if (regime == null) throw new BusinessRuleException(RuleViolation.error(Trt531Service.NO_RECORD));

    String o = Trt531Rules.t(req.overrideActivationDate());
    Trt531Dates.Disturbance dist = dao.disturbance(openingId);
    LocalDate base = Trt531Dates.base(o.isEmpty() ? null : LegacyValidators.parse(o), dist);
    // TreatmentRegimeDetailsButtonManager.getEnableCopyRegime: some listed activity has a planned date.
    boolean anyPlanned = dao.activities(regime.treatmentRegimeId()).stream()
        .anyMatch(a -> Trt531Dates.planned(base, a.offsetYears()) != null);
    if (!anyPlanned) {
      throw new BusinessRuleException(RuleViolation.fieldError("overrideActivationDate", Trt531Rules.DATE_ERROR,
          Trt531Rules.OVERRIDE_LABEL));
    }

    BigDecimal nar = dao.narArea(openingId);
    List<RuleViolation> errors = new ArrayList<>();
    List<Long> ids = new ArrayList<>();
    for (Trt531Dao.Row a : dao.activitiesForCopy(regime.treatmentRegimeId())) {
      AtuDraft d = draft(openingId, regime.orgUnitNo(), a, Trt531Dates.planned(base, a.offsetYears()), nar);
      List<RuleViolation> v = validator.validate(d);
      if (v.isEmpty()) {
        ids.add(store.add(d, user));
      } else {
        errors.addAll(v);
      }
    }
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
    return new Trt531Requests.CopyResult(openingId, ids);
  }

  /**
   * One regime activity as legacy set it on {@code results_atu} (body 233-250): org unit = the regime's org unit
   * (the 531 header's {@code org_unit_no} was passed as {@code p_org_unit_no}), opening, base, pa method /
   * technique / objectives, unit of measure ({@code RESULTS_ACTIVITY.get_unit_of_measure}), pa completion date =
   * the planned date, pa amount = the opening NAR, {@code results_ind = 'N'}, revision 1. As results_ind is 'N', the
   * core routes the pa values to the planned columns.
   */
  AtuDraft draft(long openingId, Long orgUnitNo, Trt531Dao.Row a, LocalDate planned, BigDecimal nar) {
    String technique = Trt531Rules.n(a.technique());
    String method = Trt531Rules.n(a.method());
    String baseCode = Trt531Rules.n(a.base());
    return AtuDraft.create()
        .set(AtuColumn.ORG_UNIT_NO, orgUnitNo)
        .set(AtuColumn.OPENING_ID, openingId)
        .set(AtuColumn.SILV_BASE_CODE, baseCode)
        .pa(AtuPa.METHOD_CODE, method)
        .pa(AtuPa.TECHNIQUE_CODE, technique)
        .pa(AtuPa.OBJECTIVE_CODE_1, Trt531Rules.n(a.objective1()))
        .pa(AtuPa.OBJECTIVE_CODE_2, Trt531Rules.n(a.objective2()))
        .pa(AtuPa.OBJECTIVE_CODE_3, Trt531Rules.n(a.objective3()))
        .set(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, atuDao.unitOfMeasure(baseCode, technique, method))
        .pa(AtuPa.COMPLETION_DATE, planned)
        .pa(AtuPa.TREATMENT_AMOUNT, nar)
        .set(AtuColumn.RESULTS_IND, "N")
        .revisionCount(1L);
  }
}
