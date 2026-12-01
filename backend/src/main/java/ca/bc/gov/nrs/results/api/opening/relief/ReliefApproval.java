package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.ReliefApprover;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppRow;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppValues;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.OpeningFacts;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS108 Approve and Not Approve: {@code RESULTS_108_FRPA_APP.approve} / {@code MAINLINE('REJECT')}
 * (plsql-catalog.md "RESULTS_108_FRPA_APP.approve"), with the action's e-mails
 * ({@code Results108FRPAAppAction.handleApprove / handleReject}, inbox {@code handleReliefApprove}). Implements the
 * inbox contract {@link ReliefApprover}; the 108 screen calls {@link #approveFromScreen} (adds the key-changed and
 * revision checks legacy's screen had).
 *
 * <p>Server-side checks (S-items; legacy relied on the inbox listing only SUB applications and on button rules):
 * the APPROVE / NOT APPROVE WebADE action (108 or inbox), the application still SUB, and
 * {@code USER_CAN_UPDATE_OPENING} (the district fence: a ministry approver of another district, below region/HQ,
 * is refused).
 */
@Service
public class ReliefApproval implements ReliefApprover {

  /** The inbox's Approve action (RESULTS201 row Approve / Approve Selected): same roles as 108 Approve. */
  static final String INBOX_APPROVE = "RESULTS201INBOXSRCHACTION/Approve";
  static final String INBOX_NOT_APPROVE = "RESULTS201INBOXSRCHACTION/Not Approve";
  static final String DUP_APP = "results.web.usr.database.record.SilvReliefApp";
  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String FORBIDDEN = "results.error.forbidden";
  /** results.properties: {0} = an already-resolved message (e-mail warnings inside an {@link ApprovalOutcome}). */
  static final String RESOLVED = "results.relief.message";
  static final String MODIFIED_DESC = "Opening has been modified.";

  private final Frpa108Dao dao;
  private final ReliefAccess access;
  private final ResultsAccessGuard guard;
  private final AuditService audit;
  private final AtuDao atuDao;
  private final AtuValidator validator;
  private final AtuStore store;
  private final ObjectProvider<ReliefAmendmentWorkflow> amendments;
  private final ReliefMail mail;
  private final TombstoneService tombstones;
  private final Clock clock;

  @Autowired
  public ReliefApproval(Frpa108Dao dao, ReliefAccess access, ResultsAccessGuard guard, AuditService audit,
      AtuDao atuDao, AtuValidator validator, AtuStore store, ObjectProvider<ReliefAmendmentWorkflow> amendments,
      ReliefMail mail, TombstoneService tombstones) {
    this(dao, access, guard, audit, atuDao, validator, store, amendments, mail, tombstones,
        Clock.systemDefaultZone());
  }

  ReliefApproval(Frpa108Dao dao, ReliefAccess access, ResultsAccessGuard guard, AuditService audit, AtuDao atuDao,
      AtuValidator validator, AtuStore store, ObjectProvider<ReliefAmendmentWorkflow> amendments, ReliefMail mail,
      TombstoneService tombstones, Clock clock) {
    this.dao = dao;
    this.access = access;
    this.guard = guard;
    this.audit = audit;
    this.atuDao = atuDao;
    this.validator = validator;
    this.store = store;
    this.amendments = amendments;
    this.mail = mail;
    this.tombstones = tombstones;
    this.clock = clock;
  }

  /** Result of an approve / not approve: the e-mail warnings (resolved) for the screen. */
  public record Decision(long openingId, long applicationId, List<UiMessage> mailMessages) {}

  /** Inbox row Approve / Approve Selected (legacy GET then APPROVE: no revision or key check). */
  @Override
  @Transactional
  public ApprovalOutcome approve(long reliefApplicationId, UserContext user) {
    Decision d = run(reliefApplicationId, null, user);
    List<RuleViolation> out = new ArrayList<>();
    out.add(RuleViolation.warning(SAVE_SUCCESS));
    d.mailMessages().forEach(m -> out.add(resolved(m)));
    return new ApprovalOutcome(out);
  }

  /** The 108 screen's Approve: the caller has run the key-changed test; the application's revision must match. */
  @Transactional
  public Decision approveFromScreen(long applicationId, long revisionCount, UserContext user) {
    return run(applicationId, revisionCount, user);
  }

  Decision run(long id, Long expectedRevision, UserContext user) {
    if (!access.mayApprove() && !access.can(INBOX_APPROVE)) {
      throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    }
    AppRow app = lockSubmitted(id, expectedRevision);
    long openingId = app.openingId();
    guard.assertCanUpdateOpening(openingId, user);
    OpeningFacts op = opening(openingId);
    String today = today();

    // approve step 1: DELETE RESULTS_INBOX_PREVIEW; step 2: save(status APP, approved by / date).
    dao.deletePreview(id);
    AppValues v = effectiveAmendment(AppValues.of(app), openingId, op.statusCode(), dao)
        .withStatus("APP").withApproved(today, user.userId());
    if (dao.duplicateApplication(id, app.atuId(), openingId)) {
      throw new BusinessRuleException(RuleViolation.error(DUP_APP));
    }
    dao.update(id, app.revisionCount(), v, user);

    // step 3: APP event, the planned regimes as planned activities, then the pending amendment.
    AuditContext ev = audit.startEvent(AuditEventRequest.forOpening(openingId, "APP", MODIFIED_DESC, user.userId())
        .withAmendmentNumber(v.openingAmendmentNumber() == null ? null : v.openingAmendmentNumber().intValue()));
    insertActivities(openingId, id, op.adminDistrictNo(), LocalDate.parse(today));
    OpeningFacts after = opening(openingId);
    if ("SUB".equals(after.statusCode()) && dao.submittedCount(openingId) == 0) {
      amendments().approveAmendment(openingId, after.revisionCount(), user);
    }

    AppRow saved = dao.find(id);
    List<UiMessage> msgs = mail.decision(openingId, keys(openingId, user), op.adminDistrictNo(), saved,
        ReliefMail.APPROVED, ev.eventId());
    return new Decision(openingId, id, msgs);
  }

  /**
   * Not Approve / Reject ({@code MAINLINE('REJECT')}): {@code rejectCommentRequired}; delete the pre-approval;
   * {@code save} with status DFT and the comment (submitted by / date kept); no audit event; the decision e-mails
   * with "Rejected". Legacy ran no key-changed test for it.
   */
  @Transactional
  public Decision notApprove(long applicationId, Long revisionCount, String rejectComment, UserContext user) {
    Frpa108Rules.reject(rejectComment).throwIfAny();
    if (!access.mayNotApprove() && !access.can(INBOX_NOT_APPROVE)) {
      throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    }
    AppRow app = lockSubmitted(applicationId, revisionCount);
    long openingId = app.openingId();
    guard.assertCanUpdateOpening(openingId, user);
    OpeningFacts op = opening(openingId);
    dao.deletePreview(applicationId);
    AppValues v = effectiveAmendment(AppValues.of(app), openingId, op.statusCode(), dao)
        .withStatus("DFT").withRejectComment(rejectComment);
    if (dao.duplicateApplication(applicationId, app.atuId(), openingId)) {
      throw new BusinessRuleException(RuleViolation.error(DUP_APP));
    }
    dao.update(applicationId, app.revisionCount(), v, user);
    AppRow saved = dao.find(applicationId);
    List<UiMessage> msgs = mail.decision(openingId, keys(openingId, user), op.adminDistrictNo(), saved,
        ReliefMail.REJECTED, null);
    return new Decision(openingId, applicationId, msgs);
  }

  /**
   * Inbox row Not Approve on a Relief row (legacy {@code handleReliefReject}): the same checks, write and e-mails as
   * {@link #notApprove}, without a revision check (legacy re-read the row first). Returns "Save successful." and
   * the e-mail warnings, like {@link #approve}.
   */
  @Transactional
  public ApprovalOutcome reject(long reliefApplicationId, String rejectNote, UserContext user) {
    Decision d = notApprove(reliefApplicationId, null, rejectNote, user);
    List<RuleViolation> out = new ArrayList<>();
    out.add(RuleViolation.warning(SAVE_SUCCESS));
    d.mailMessages().forEach(m -> out.add(resolved(m)));
    return new ApprovalOutcome(out);
  }

  /**
   * The application, locked, at the expected revision (when given), and still SUB (S-item: approving or rejecting
   * anything else is refused as stale, as the inbox row would be).
   */
  AppRow lockSubmitted(long id, Long expectedRevision) {
    Long rc = dao.lockRevision(id);
    if (rc == null) throw new BusinessRuleException(RevisionCheck.modified2());
    if (expectedRevision != null && !expectedRevision.equals(rc)) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_108_FRPAAPP", "SAVE", "SILV_RELIEF_APPLICATION"));
    }
    AppRow app = dao.find(id);
    if (app == null || !"SUB".equals(app.statusCode())) {
      throw new BusinessRuleException(RevisionCheck.modified2());
    }
    return app;
  }

  /**
   * {@code insert_activities}: each regime becomes a planned activity ({@code results_atu.init}, results_ind 'N',
   * org unit = the opening's district, pa completion = the approval date, base, pa technique / method / fund, unit
   * of measure {@code NVL(get_unit_of_measure, 'HA')}, licensee id, pa amount and cost, revision 1), validated and
   * added when valid; the errors of all regimes accumulate and roll the approval back. {@code ACTIVITY_TU_SEQ_NO}
   * is MAX + 1 per insert ({@link AtuStore#add}), as legacy's counter.
   *
   * <p>Legacy stamped each activity with the regime row's entry / update user ({@code set_entry_userid},
   * {@code set_update_userid}); the core stamps one user, so the regime's update user is used for both (kept as
   * closely as the core allows; listed for the register).
   */
  void insertActivities(long openingId, long applicationId, Long orgUnitNo, LocalDate approvedDate) {
    List<RuleViolation> errors = new ArrayList<>();
    for (Frpa108Dao.RegimeRow r : dao.regimes(applicationId)) {
      String tech = Frpa108Dao.blankToNull(r.techniqueCode());
      String method = Frpa108Dao.blankToNull(r.methodCode());
      String uom = atuDao.unitOfMeasure(r.baseCode(), tech, method);
      AtuDraft d = AtuDraft.create()
          .set(AtuColumn.RESULTS_IND, "N")
          .set(AtuColumn.ORG_UNIT_NO, orgUnitNo)
          .set(AtuColumn.OPENING_ID, openingId)
          .pa(AtuPa.COMPLETION_DATE, approvedDate)
          .set(AtuColumn.SILV_BASE_CODE, r.baseCode())
          .pa(AtuPa.TECHNIQUE_CODE, tech)
          .pa(AtuPa.METHOD_CODE, method)
          .pa(AtuPa.FUND_SRCE_CODE, Frpa108Dao.blankToNull(r.fundSourceCode()))
          .set(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, uom == null ? "HA" : uom)
          .set(AtuColumn.ACTIVITY_LICENSEE_ID, Frpa108Dao.blankToNull(r.activityLicenseeId()))
          .pa(AtuPa.TREATMENT_AMOUNT, r.treatmentAmount())
          .pa(AtuPa.TREATMENT_COST, r.plannedTreatmentCost())
          .revisionCount(1L);
      List<RuleViolation> v = validator.validate(d);
      if (v.isEmpty()) {
        store.add(d, regimeUser(r));
      } else {
        errors.addAll(v);
      }
    }
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
  }

  /** The user legacy stamped on the new activity: the regime row's update user. */
  static UserContext regimeUser(Frpa108Dao.RegimeRow r) {
    return new UserContext(r.updateUserid(), null, false, null, "", "", "");
  }

  /**
   * GET_SILV_APP step 6 as the screen then saved it: an application without an amendment, on an AMD or SUB opening,
   * takes the opening's current amendment ({@code MAX(OPENING_AMENDMENT_HISTORY.opening_amendment_number)}).
   */
  static AppValues effectiveAmendment(AppValues v, long openingId, String openingStatus, Frpa108Dao dao) {
    if (v.openingAmendmentNumber() != null || !isAmdOrSub(openingStatus)) return v;
    Long n = dao.currentAmendmentNumber(openingId);
    return n == null ? v : v.withAmendment(openingId, n);
  }

  static boolean isAmdOrSub(String status) {
    return "SUB".equals(status) || "AMD".equals(status);
  }

  private OpeningFacts opening(long openingId) {
    OpeningFacts op = dao.opening(openingId);
    if (op == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return op;
  }

  private TombstoneKeys keys(long openingId, UserContext user) {
    return tombstones.get(openingId, user).keys();
  }

  private ReliefAmendmentWorkflow amendments() {
    ReliefAmendmentWorkflow w = amendments.getIfAvailable();
    if (w == null) throw new IllegalStateException("No ReliefAmendmentWorkflow bean (inbox amendment workflow)");
    return w;
  }

  private String today() {
    return LocalDate.now(clock).toString();
  }

  static RuleViolation resolved(UiMessage m) {
    return new RuleViolation(RESOLVED, List.of(m.text()),
        m.kind() == UiMessage.Kind.ERROR ? RuleViolation.Severity.ERROR : RuleViolation.Severity.MESSAGE, null);
  }
}
