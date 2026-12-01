package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentFileSizes;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppRow;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppValues;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.OpeningFacts;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Views.View;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneSearchRequest;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.KeyChangedGuard;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS108 FRPA s.108 Application ({@code Results108FRPAAppAction} / {@code Results108FRPAAppForm},
 * {@code RESULTS_108_FRPA_APP}; docs/legacy/screens.md "RESULTS108 FRPA Application", plsql-catalog.md
 * "RESULTS_108_FRPA_APP"). Writes follow docs/opening-writes.md: key-changed test and USER_CAN_UPDATE_OPENING
 * ({@link OpeningWriteSupport#begin}), then the legacy button rules, enforced here (S-items):
 * <ul>
 *   <li>Save, Submit, Delete, Save / Delete Activity, attachments: SYSTEM_ADMIN, APPROVAL or DECLARATION, the
 *       {@code RESULTS325MILESTONESACTION/Save} action (register S5, kept) and the opening security
 *       ({@code editEnabled}); otherwise {@code results.error.forbidden}.</li>
 *   <li>Save / Submit / Delete / Delete Activity / attachment delete: application status blank or DFT; Save
 *       Activity and attachment save: an application in DFT; Submit: an existing application.</li>
 *   <li>Approve / Not Approve: see {@link ReliefApproval}. Pre-Approve: a PREVIEW user without Approve, no
 *       pre-approval yet, application SUB.</li>
 *   <li>The disturbance must be one of the opening's DN, results_ind 'Y' activities; regimes and attachments must
 *       belong to the application, the application to the opening.</li>
 * </ul>
 */
@Service
public class Frpa108Service {

  static final String FORBIDDEN = "results.error.forbidden";
  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String DELETE_SUCCESS = "results.web.warning.delete.success";
  static final String DUP_APP = "results.web.usr.database.record.SilvReliefApp";
  static final String DUP_REGIME = "results.web.usr.database.record.SilvReliefActivity";
  static final String NOT_FOUND = "results.web.usr.database.no.records.found";
  static final String DFT = "DFT";

  private final Frpa108Dao dao;
  private final TombstoneService tombstones;
  private final OpeningWriteSupport writes;
  private final ReliefAccess access;
  private final ReliefApproval approval;
  private final ReliefMail mail;
  private final AuditService audit;
  private final CodeListService codes;
  private final AttachmentFileSizes sizes;
  private final StoredObjects stored;
  private final ObjectProvider<InboxPreApproval> preApprovals;
  private final ObjectProvider<ReliefAmendmentWorkflow> amendments;
  private final MessageSource messages;
  private final Clock clock;

  @Autowired
  public Frpa108Service(Frpa108Dao dao, TombstoneService tombstones, OpeningWriteSupport writes, ReliefAccess access,
      ReliefApproval approval, ReliefMail mail, AuditService audit, CodeListService codes, AttachmentFileSizes sizes,
      StoredObjects stored, ObjectProvider<InboxPreApproval> preApprovals,
      ObjectProvider<ReliefAmendmentWorkflow> amendments, MessageSource messages) {
    this(dao, tombstones, writes, access, approval, mail, audit, codes, sizes, stored, preApprovals, amendments,
        messages, Clock.systemDefaultZone());
  }

  Frpa108Service(Frpa108Dao dao, TombstoneService tombstones, OpeningWriteSupport writes, ReliefAccess access,
      ReliefApproval approval, ReliefMail mail, AuditService audit, CodeListService codes, AttachmentFileSizes sizes,
      StoredObjects stored, ObjectProvider<InboxPreApproval> preApprovals,
      ObjectProvider<ReliefAmendmentWorkflow> amendments, MessageSource messages, Clock clock) {
    this.dao = dao;
    this.tombstones = tombstones;
    this.writes = writes;
    this.access = access;
    this.approval = approval;
    this.mail = mail;
    this.audit = audit;
    this.codes = codes;
    this.sizes = sizes;
    this.stored = stored;
    this.preApprovals = preApprovals;
    this.amendments = amendments;
    this.messages = messages;
    this.clock = clock;
  }

  // ---------------------------------------------------------------- reads

  /** The tombstone Go of the 108 screen (TombstoneAction; gated on RESULTS108FRPAAPPACTION/Go). */
  @Transactional(readOnly = true)
  public Tombstone search(TombstoneSearchRequest req, UserContext user) {
    return tombstones.search(req, user);
  }

  /**
   * GET ({@code GET_SILV_APP}): the tombstone (view security) then, in legacy precedence, the application by id
   * (inbox Details), the {@code record}-th by number DESC (paging {@code <} / {@code >}), or the latest.
   */
  @Transactional(readOnly = true)
  public View get(long openingId, Long applicationId, Integer record, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    Long id;
    if (applicationId != null) {
      AppRow app = dao.find(openingId, applicationId);
      if (app == null) {
        throw new BusinessRuleException(RuleViolation.error(NOT_FOUND, "FRPA Application"));
      }
      id = applicationId;
    } else {
      List<Long> ids = dao.applicationIds(openingId);
      int n = record == null ? 1 : record;
      id = n >= 1 && n <= ids.size() ? ids.get(n - 1) : null;
    }
    return load(t, id, List.of());
  }

  /** {@code GET DISTURBANCE}: the activity's details (S-item: only the opening's DN, results_ind 'Y' activities). */
  @Transactional(readOnly = true)
  public Frpa108Views.Disturbance disturbance(long openingId, long atuId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    if (!dao.isOpeningDisturbance(openingId, atuId)) {
      throw new BusinessRuleException(RuleViolation.fieldError("disAtuId", NOT_FOUND, "Disturbance Activity"));
    }
    return dao.disturbance(atuId);
  }

  /** The screen for the opening's application {@code applicationId} (null: none), with the messages. */
  View load(Tombstone t, Long applicationId, List<UiMessage> msgs) {
    long openingId = t.openingId();
    List<Long> ids = dao.applicationIds(openingId);
    AppRow app = applicationId == null ? null : dao.find(openingId, applicationId);
    OpeningFacts op = dao.opening(openingId);
    String openingStatus = op == null ? t.openingStatusCode() : op.statusCode();

    Long amdOpeningId = app == null ? null : app.amendmentOpeningId();
    Long amdNo = app == null ? null : app.openingAmendmentNumber();
    if (amdNo == null && ReliefApproval.isAmdOrSub(openingStatus)) {
      Long n = dao.currentAmendmentNumber(openingId);
      if (n != null) {
        amdNo = n;
        amdOpeningId = openingId;
      }
    }
    List<Frpa108Views.AmendedSu> sus = ReliefApproval.isAmdOrSub(openingStatus) && amdNo != null
        ? dao.amendedSus(openingId).stream()
            .map(r -> new Frpa108Views.AmendedSu(r.standardsUnitId(), r.stockingStandardUnitId(), r.amendUpdatedInd()))
            .toList()
        : List.of();

    Frpa108Views.PreApproval preview = app == null ? null : preApproval(app.applicationId());
    String status = app == null ? "" : app.statusCode();
    boolean maintain = access.mayMaintain() && t.editEnabled();
    boolean save = (status.isEmpty() || DFT.equals(status)) && maintain;
    boolean approve = access.mayApprove();
    Frpa108Views.Buttons buttons = new Frpa108Views.Buttons(maintain, save, app != null && save,
        app != null && DFT.equals(status) && maintain, approve, access.mayNotApprove(),
        !approve && access.isPreview() && preview == null);

    return new View(t, app == null ? null : application(app), ids.size(),
        app == null ? null : ids.indexOf(app.applicationId()) + 1, amdOpeningId, amdNo,
        dao.disturbanceList(openingId).stream().map(c -> new Frpa108Views.Option(c.code(), c.description())).toList(),
        dao.forestCoverDates(openingId).stream().map(c -> new Frpa108Views.Option(c.code(), c.description()))
            .toList(),
        sus, preview, buttons, List.copyOf(msgs));
  }

  private Frpa108Views.Application application(AppRow a) {
    List<Frpa108Views.Regime> regimes = dao.regimes(a.applicationId()).stream()
        .map(r -> new Frpa108Views.Regime(r.regimeId(), r.baseCode(), r.techniqueCode(), r.methodCode(),
            r.fundSourceCode(), r.base(), r.technique(), r.method(), r.fundSource(), text(r.treatmentAmount()),
            text(r.plannedTreatmentCost()), r.activityLicenseeId(), r.revisionCount(), r.updateTimestamp()))
        .toList();
    List<Frpa108Views.Attachment> attachments = dao.attachments(a.applicationId()).stream()
        .map(r -> new Frpa108Views.Attachment(r.attachmentId(), r.name(), r.description(), r.mimeTypeCode(),
            AttachmentFileSizes.kb(sizes.bytes(r.guid())), r.updateUserid(), r.revisionCount()))
        .toList();
    Frpa108Views.Disturbance dist = new Frpa108Views.Disturbance(a.atuId(), a.disBaseCode(), a.disTechCode(),
        a.disDistDesc(), a.disSystemCode(), a.disVariantCode(), a.disPhase(), a.disStartDate(),
        a.disCompletionDate(), a.disArea(), a.disMapImageId());
    return new Frpa108Views.Application(a.applicationId(), a.applicationNo(), a.statusCode(), a.statusDesc(), dist,
        a.preEventDate(), a.postEventDate(), a.amendmentOpeningId(), a.openingAmendmentNumber(),
        a.obligationReliefInd(), a.obligationMetInd(), a.causeDamageInd(), a.officiallyInducedErrorInd(),
        a.dueDiligenceInd(), a.authorizationCheckedInd(), a.submittedDate(), a.submittedByUserid(), a.approvedDate(),
        a.approvedByUserid(), a.rejectComment(), a.revisionCount(), regimes, attachments);
  }

  /** The existing pre-approval: through the inbox's {@link InboxPreApproval} when bound, else the row id alone. */
  private Frpa108Views.PreApproval preApproval(long applicationId) {
    InboxPreApproval p = preApprovals.getIfAvailable();
    if (p != null) {
      Optional<InboxPreApproval.Preview> found = p.find(PreviewKey.relief(applicationId));
      return found.map(f -> new Frpa108Views.PreApproval(f.resultsInboxPreviewId(), nz(f.previewerUserid()),
          f.datePreviewed() == null ? "" : f.datePreviewed().toLocalDate().toString(), nz(f.previewerComment())))
          .orElse(null);
    }
    Long id = dao.previewId(applicationId);
    return id == null ? null : new Frpa108Views.PreApproval(id, "", "", "");
  }

  // ---------------------------------------------------------------- application writes

  /** The write context: the template's begin, the tombstone (for editEnabled / keys / NAR), the role rule. */
  record Ctx(OpeningWriteSupport.OpeningWriteContext op, Tombstone tombstone) {}

  Ctx maintain(long openingId, TombstoneKeyCheck keyCheck, UserContext user) {
    OpeningWriteSupport.OpeningWriteContext op = writes.begin(openingId, keyCheck, user);
    Tombstone t = tombstones.get(openingId, user);
    if (!access.mayMaintain() || !t.editEnabled()) throw forbidden();
    return new Ctx(op, t);
  }

  /** The application of the opening, or "record modified" (deleted meanwhile / not this opening's). */
  AppRow application(long openingId, long applicationId) {
    AppRow a = dao.find(openingId, applicationId);
    if (a == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return a;
  }

  /**
   * Save ({@code MAINLINE('SAVE')} with status DFT): the Save validators, key test, write fence, button rules, then
   * {@code find_dup_applications} and insert / update. The saved application is shown afterwards (legacy re-read by
   * position, which after Add New could show another application).
   */
  @Transactional
  public View save(long openingId, Frpa108Views.SaveRequest req, UserContext user) {
    Frpa108Rules.save(req).throwIfAny();
    Ctx ctx = maintain(openingId, req.keyCheck(), user);
    long atuId = disturbanceOf(openingId, req.disAtuId());
    AppRow existing = req.applicationId() == null ? null : editable(openingId, req.applicationId(), req.revisionCount());
    AppValues v = ReliefApproval.effectiveAmendment(values(req, atuId, existing), openingId,
        ctx.op().openingStatusCode(), dao).withStatus(DFT);
    long id = write(openingId, existing, req.revisionCount(), v, user);
    return load(ctx.tombstone(), id, List.of(info(SAVE_SUCCESS)));
  }

  /**
   * Submit ({@code SAVE} with status SUB, submitted by / date): the Submit validators, the Save rules, then for an
   * AMD opening with an amendment the SUB audit event and {@code SUBMIT_AMENDMENT}; the three submit e-mails.
   */
  @Transactional
  public View submit(long openingId, Frpa108Views.SaveRequest req, UserContext user) {
    if (req.applicationId() == null) throw forbidden(); // getSubmitIsEnabled: the application must exist
    OpeningFacts facts = dao.opening(openingId);
    AppRow current = dao.find(openingId, req.applicationId());
    if (facts == null || current == null) throw new BusinessRuleException(RevisionCheck.modified2());
    Long amdOpeningId = ReliefApproval.effectiveAmendment(AppValues.of(current), openingId, facts.statusCode(), dao)
        .amendmentOpeningId();
    Frpa108Rules.submit(req, facts.statusCode(), amdOpeningId).throwIfAny();

    Ctx ctx = maintain(openingId, req.keyCheck(), user);
    long atuId = disturbanceOf(openingId, req.disAtuId());
    AppRow existing = editable(openingId, req.applicationId(), req.revisionCount());
    AppValues v = ReliefApproval.effectiveAmendment(values(req, atuId, existing), openingId,
        ctx.op().openingStatusCode(), dao).withStatus("SUB").withSubmitted(today(), user.userId());
    long id = write(openingId, existing, req.revisionCount(), v, user);

    Long eventId = null;
    OpeningFacts op = dao.opening(openingId);
    if (op != null && "AMD".equals(op.statusCode()) && v.openingAmendmentNumber() != null) {
      AuditContext ev = audit.startEvent(AuditEventRequest.forOpening(openingId, "SUB", ReliefApproval.MODIFIED_DESC,
          user.userId()).withAmendmentNumber(v.openingAmendmentNumber().intValue()));
      eventId = ev.eventId();
      ReliefAmendmentWorkflow w = amendments.getIfAvailable();
      if (w == null) throw new IllegalStateException("No ReliefAmendmentWorkflow bean (inbox amendment workflow)");
      w.submitAmendment(openingId, op.revisionCount(), user);
    }
    AppRow saved = dao.find(openingId, id);
    List<UiMessage> msgs = new ArrayList<>(
        mail.submitted(openingId, ctx.tombstone().keys(), adminDistrict(op, ctx.tombstone()), saved, eventId, user));
    msgs.add(info(SAVE_SUCCESS));
    return load(tombstones.get(openingId, user), id, msgs);
  }

  /**
   * Delete ({@code MAINLINE('DELETE')} → {@code remove}): attachments, regimes, application; the attachment objects
   * after the commit (legacy left them in storage); {@code hqFrpaDeleteEmail} to the district; then the latest
   * application is shown.
   */
  @Transactional
  public View delete(long openingId, long applicationId, Frpa108Views.DeleteRequest req, UserContext user) {
    Ctx ctx = maintain(openingId, req.keyCheck(), user);
    AppRow app = editable(openingId, applicationId, req.revisionCount());
    List<String> guids = dao.attachments(applicationId).stream().map(Frpa108Dao.AttachmentRow::guid)
        .filter(g -> g != null && !g.isEmpty()).toList();
    dao.remove(applicationId, req.revisionCount());
    guids.forEach(stored::deleteAfterCommit);
    OpeningFacts op = dao.opening(openingId);
    List<UiMessage> msgs = new ArrayList<>(
        mail.deleted(openingId, ctx.tombstone().keys(), adminDistrict(op, ctx.tombstone()), app));
    msgs.add(info(DELETE_SUCCESS));
    List<Long> ids = dao.applicationIds(openingId);
    return load(ctx.tombstone(), ids.isEmpty() ? null : ids.get(0), msgs);
  }

  /** The application, editable (status blank / DFT, {@code getSaveIsEnabled}), locked at the given revision. */
  private AppRow editable(long openingId, long applicationId, Long revisionCount) {
    AppRow a = application(openingId, applicationId);
    if (!DFT.equals(a.statusCode()) && !a.statusCode().isEmpty()) throw forbidden();
    if (revisionCount == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.lockRevision(applicationId);
    return a;
  }

  private long write(long openingId, AppRow existing, Long revisionCount, AppValues v, UserContext user) {
    Long id = existing == null ? null : existing.applicationId();
    if (dao.duplicateApplication(id, v.atuId(), openingId)) {
      throw new BusinessRuleException(RuleViolation.fieldError("disAtuId", DUP_APP));
    }
    if (existing == null) return dao.insert(openingId, v, user);
    dao.update(existing.applicationId(), revisionCount, v, user);
    return existing.applicationId();
  }

  /** The form's values over the row's (submitted / approved / reject / amendment kept from the row). */
  static AppValues values(Frpa108Views.SaveRequest r, long atuId, AppRow existing) {
    return new AppValues(atuId, existing == null ? DFT : existing.statusCode(), r.preEventForestCoverDate(),
        r.postEventForestCoverDate(), existing == null ? null : existing.amendmentOpeningId(),
        existing == null ? null : existing.openingAmendmentNumber(), Frpa108Rules.yn(r.obligationReliefInd()),
        Frpa108Rules.yn(r.obligationMetInd()), Frpa108Rules.yn(r.causeDamageInd()),
        Frpa108Rules.yn(r.officiallyInducedErrorInd()), Frpa108Rules.yn(r.dueDiligenceInd()),
        Frpa108Rules.yn(r.authorizationCheckedInd()), existing == null ? null : existing.submittedDate(),
        existing == null ? null : existing.submittedByUserid(), existing == null ? null : existing.approvedDate(),
        existing == null ? null : existing.approvedByUserid(), existing == null ? null : existing.rejectComment());
  }

  /** The disturbance id: numeric and one of the opening's DN, results_ind 'Y' activities (S-item). */
  private long disturbanceOf(long openingId, String disAtuId) {
    try {
      long id = Long.parseLong(disAtuId.trim());
      if (dao.isOpeningDisturbance(openingId, id)) return id;
    } catch (RuntimeException e) {
      // falls through to the error
    }
    throw new BusinessRuleException(RuleViolation.fieldError("disAtuId", NOT_FOUND, "Disturbance Activity"));
  }

  private static Long adminDistrict(OpeningFacts op, Tombstone t) {
    if (op != null && op.adminDistrictNo() != null) return op.adminDistrictNo();
    try {
      return Long.valueOf(t.keys().orgUnitNo());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  // ---------------------------------------------------------------- regimes

  /**
   * Save Activity ({@code SAVE ITEM} → {@code save_relief_atu_regime}): the Save Activity validators, key test, write
   * fence, {@code getSaveActivityIsEnabled}, {@code find_dup_activities}, insert / update.
   */
  @Transactional
  public View saveRegime(long openingId, long applicationId, Frpa108Views.RegimeRequest req, UserContext user) {
    Tombstone t = tombstones.get(openingId, user);
    Frpa108Rules.saveActivity(req, t.narArea(), codes::list, LocalDate.now(clock)).throwIfAny();
    Ctx ctx = maintain(openingId, req.keyCheck(), user);
    AppRow app = application(openingId, applicationId);
    if (!DFT.equals(app.statusCode())) throw forbidden();
    Frpa108Dao.RegimeValues v = new Frpa108Dao.RegimeValues(req.silvBaseCode(), nz(req.silvTechniqueCode()),
        nz(req.silvMethodCode()), req.silvFundSourceCode(), new BigDecimal(req.treatmentAmount().trim()),
        new BigDecimal(req.fundingCost().trim()), nz(req.activityLicenseeId()));
    if (req.regimeId() != null) {
      requireRegime(applicationId, req.regimeId());
      if (req.regimeRevisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    }
    if (dao.duplicateRegime(applicationId, req.regimeId(), v.base(), v.technique(), v.method(), v.treatmentAmount())) {
      throw new BusinessRuleException(RuleViolation.error(DUP_REGIME));
    }
    if (req.regimeId() == null) {
      dao.insertRegime(applicationId, v, user);
    } else {
      dao.updateRegime(applicationId, req.regimeId(), req.regimeRevisionCount(), v, user);
    }
    return load(ctx.tombstone(), applicationId, List.of(info(SAVE_SUCCESS)));
  }

  /** Delete Activity ({@code DELETE ITEM}): key test, fence, {@code getSaveIsEnabled}, the regime of this application. */
  @Transactional
  public View deleteRegime(long openingId, long applicationId, long regimeId, Frpa108Views.DeleteRequest req,
      UserContext user) {
    Ctx ctx = maintain(openingId, req.keyCheck(), user);
    AppRow app = application(openingId, applicationId);
    if (!DFT.equals(app.statusCode()) && !app.statusCode().isEmpty()) throw forbidden();
    requireRegime(applicationId, regimeId);
    if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.deleteRegime(applicationId, regimeId, req.revisionCount());
    return load(ctx.tombstone(), applicationId, List.of(info(DELETE_SUCCESS)));
  }

  private void requireRegime(long applicationId, long regimeId) {
    if (dao.regimes(applicationId).stream().noneMatch(r -> r.regimeId() == regimeId)) {
      throw new BusinessRuleException(RuleViolation.error(RevisionCheck.MODIFIED, "RESULTS_108_FRPAAPP", "SAVE",
          "SILV_RELIEF_ATU_REGIME"));
    }
  }

  // ---------------------------------------------------------------- decisions

  /** Approve from the screen: key-changed test (legacy), then {@link ReliefApproval#approveFromScreen}. */
  @Transactional
  public View approve(long openingId, long applicationId, Frpa108Views.ApproveRequest req, UserContext user) {
    KeyChangedGuard.assertUnchanged(openingId, req.keyCheck());
    application(openingId, applicationId);
    if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    ReliefApproval.Decision d = approval.approveFromScreen(applicationId, req.revisionCount(), user);
    List<UiMessage> msgs = new ArrayList<>(d.mailMessages());
    msgs.add(info(SAVE_SUCCESS));
    return load(tombstones.get(openingId, user), applicationId, msgs);
  }

  /** Not Approve from the screen ({@link ReliefApproval#notApprove}). */
  @Transactional
  public View notApprove(long openingId, long applicationId, Frpa108Views.RejectRequest req, UserContext user) {
    Frpa108Rules.reject(req.rejectComment()).throwIfAny();
    application(openingId, applicationId);
    ReliefApproval.Decision d = approval.notApprove(applicationId, req.revisionCount(), req.rejectComment(), user);
    List<UiMessage> msgs = new ArrayList<>(d.mailMessages());
    msgs.add(info(SAVE_SUCCESS));
    return load(tombstones.get(openingId, user), applicationId, msgs);
  }

  /**
   * Pre-Approve ({@code RESULTS_INBOX_PREVIEW_PKG.MAINLINE('SAVE')} through {@link InboxPreApproval}):
   * {@code getIsPreviewVisible} (PREVIEW, not Approve-enabled, none yet) and the application SUB; legacy re-read
   * without a message.
   */
  @Transactional
  public View preApprove(long openingId, long applicationId, Frpa108Views.PreApproveRequest req, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    if (access.mayApprove() || !access.isPreview()) throw forbidden();
    AppRow app = application(openingId, applicationId);
    if (!"SUB".equals(app.statusCode())) throw new BusinessRuleException(RevisionCheck.modified2());
    InboxPreApproval p = preApprovals.getIfAvailable();
    if (p == null) throw new IllegalStateException("No InboxPreApproval bean (inbox pre-approval)");
    p.preApprove(PreviewKey.relief(applicationId), req == null ? null : req.comment(), user);
    return load(t, applicationId, List.of());
  }

  // ---------------------------------------------------------------- helpers

  static BusinessRuleException forbidden() {
    return new BusinessRuleException(RuleViolation.error(FORBIDDEN));
  }

  UiMessage info(String key) {
    return UiMessage.info(messages.getMessage(key, null, key, Locale.CANADA));
  }

  private String today() {
    return LocalDate.now(clock).toString();
  }

  private static String text(BigDecimal b) {
    return b == null ? "" : b.toPlainString();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }
}
