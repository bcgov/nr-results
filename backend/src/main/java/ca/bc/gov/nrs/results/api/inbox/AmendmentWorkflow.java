package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteCascade;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ActionRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ActionResult;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The opening / amendment workflow core of {@code RESULTS_201_INBOX_SRCH.MAINLINE} with the matching
 * {@code Results201InboxSrchAction} handlers (docs/legacy/plsql-catalog.md "RESULTS_201_INBOX_SRCH";
 * docs/legacy/screens.md "RESULTS201 Inbox Search"; docs/inbox.md). Reusable by any screen; each method is one
 * transaction (joins the caller's), throws {@link BusinessRuleException} with the legacy keys, and returns
 * the screen messages legacy added (success, then any e-mail warning).
 *
 * <ul>
 *   <li>{@link #approveAmendment}: ACCEPT of a SUB amendment ({@code approve_amendment} + licensee e-mail).</li>
 *   <li>{@link #rejectAmendment}: REJECT, SUB → AMD with the reject note in the REJ event (+ e-mail).</li>
 *   <li>{@link #submitAmendment}: SUBMIT, AMD → SUB (the RESULTS310 port) + district and licensee e-mails.</li>
 *   <li>{@link #acceptDraft}: ACCEPT of a DFT opening (CHANGE 'DFT', DFT → APP).</li>
 *   <li>{@link #removeDraft}: REMOVE of a DFT opening (DEL event + {@code RESULTS_DELETE_OPENING}).</li>
 * </ul>
 *
 * <p>Server-side checks legacy only had in the buttons (S-items, see docs/inbox.md): USER_CAN_UPDATE_OPENING
 * on every write; the opening's current status (SUB for approve / reject, AMD for submit, DFT for accept and
 * remove); the search-time revision count for approve (legacy ignored it); Accept only for a system admin or
 * a user of the opening's district.
 */
@Service
public class AmendmentWorkflow {

  private static final Logger LOG = LoggerFactory.getLogger(AmendmentWorkflow.class);

  public static final String MODIFIED_INBOX = "results.web.usr.database.record.modified.inbox";
  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String DELETE_SUCCESS = "results.web.warning.delete.success";
  /** New key (results.properties): Accept server-side district rule. */
  static final String ACCEPT_DISTRICT = "results.inbox.accept.district";
  /** RESULTS201's Reject Note: {@code StringLengthValidator(1800)}. */
  static final int REJECT_NOTE_MAX = 1800;

  private final OpeningWriteSupport writes;
  private final AmendmentDao dao;
  private final AmendmentCopy copy;
  private final PreviewDao previews;
  private final AuditService audit;
  private final MilestoneRecalc milestoneRecalc;
  private final OpeningDeleteCascade deleteCascade;
  private final StoredObjects objects;
  private final Ssu310Service ssu310;
  private final AmendmentMail mail;
  private final MessageSource messages;

  public AmendmentWorkflow(OpeningWriteSupport writes, AmendmentDao dao, AmendmentCopy copy, PreviewDao previews,
      AuditService audit, MilestoneRecalc milestoneRecalc, OpeningDeleteCascade deleteCascade,
      StoredObjects objects, Ssu310Service ssu310, AmendmentMail mail, MessageSource messages) {
    this.writes = writes;
    this.dao = dao;
    this.copy = copy;
    this.previews = previews;
    this.audit = audit;
    this.milestoneRecalc = milestoneRecalc;
    this.deleteCascade = deleteCascade;
    this.objects = objects;
    this.ssu310 = ssu310;
    this.mail = mail;
    this.messages = messages;
  }

  /**
   * ACCEPT of a submitted amendment: MAINLINE's APP event "Opening is approved." (status APP, current
   * amendment number), then {@code APPROVE_AMENDMENT}: auditing off; {@code prepare_for_copy},
   * {@code copy_amendment}, {@code recalc_standards_from_geom}, {@code delete_stocking_amendment}, the
   * amendment's pre-approval deleted; auditing back on under the APP event; OPENING_AMENDMENT_HISTORY approved
   * and OPENING to APP (no revision check in legacy: 0 rows is {@code record.modified} with no parameters);
   * with a compliance date rule for the category, {@code UPDATE_OPENING_MILESTONES(..., 'N')} (each SU's
   * milestones reconciled, cut block status untouched). Then "Save successful." and the "approved" e-mail.
   *
   * @param expectedRevision OPENING.REVISION_COUNT the approver saw (search row); null skips the check
   */
  @Transactional
  public List<UiMessage> approveAmendment(long openingId, Long expectedRevision, UserContext user) {
    OpeningWriteContext op = begin(openingId, user);
    requireRevision(op, expectedRevision);
    requireStatus(op, "SUB");
    Integer amd = dao.currentAmendmentNumber(openingId);
    String[] submission = dao.submission(openingId, amd);

    audit.startEvent(AuditEventRequest.forOpening(openingId, "APP", "Opening is approved.",
        user.userId()).withAmendmentNumber(amd).withOpeningStatus("APP"));
    approveAmendmentRows(openingId, amd, user);
    Long eventId = dao.lastAuditEventId(openingId);
    List<UiMessage> out = new ArrayList<>(List.of(UiMessage.info(text(SAVE_SUCCESS))));
    out.addAll(mail.decision(openingId, true, submission[0], submission[1], "", eventId));
    return out;
  }

  /**
   * The bare {@code RESULTS_201_INBOX_SRCH.APPROVE_AMENDMENT} under the caller's current audit event (APP): auditing
   * off for {@code prepare_for_copy}, {@code copy_amendment}, {@code recalc_standards_from_geom},
   * {@code delete_stocking_amendment} and the pre-approval delete; back on for OPENING_AMENDMENT_HISTORY approved and
   * OPENING to APP (no revision check in legacy); then {@code UPDATE_OPENING_MILESTONES(..., 'N')} when the category
   * has a compliance date rule. No checks, event or e-mail: the inbox ({@link #approveAmendment}) and RESULTS108
   * (through {@link ReliefAmendmentAdapter}) do their own, as legacy's callers did.
   */
  @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
  public void approveAmendmentRows(long openingId, Integer amd, UserContext user) {
    AuditContext app = audit.preserve();
    audit.stop();
    copy.prepareForCopy(openingId);
    copy.copyAmendment(openingId, amd);
    copy.recalcStandardsFromGeom(openingId);
    copy.deleteStockingAmendment(openingId);
    previews.deleteForAmendment(openingId, amd);
    audit.recover(app);

    if (dao.approveAmendmentHistory(openingId, amd, user.userId()) <= 0) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified"));
    }
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    if (dao.approveAmendedOpening(openingId, user.userId()) <= 0) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified"));
    }
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
    if (dao.hasComplianceDateRule(openingId)) {
      // UPDATE_OPENING_MILESTONES(p_opening_id, user, 'N'): reconcile only, no cut block status.
      for (Long ssu : dao.standardsUnitIds(openingId)) {
        milestoneRecalc.reconcileSuMilestones(openingId, ssu, user);
      }
    }
  }

  /** Current amendment number ({@code RESULTS_GET_AMENDMENT_NUMBER}). */
  public Integer currentAmendmentNumber(long openingId) {
    return dao.currentAmendmentNumber(openingId);
  }

  /**
   * REJECT ("Not Approve") of a submitted amendment: validators {@code rejectNoteLength} (1800) and
   * {@code rejectNoteRequired}; REJ event "Opening amendment is rejected, status set back to AMD(amended).
   * Rejection note contents: &lt;note&gt;" (status APP "so change in status is audited"); CHANGE 'SUB': the
   * amendment's pre-approval deleted, OPENING_AMENDMENT_HISTORY touched (0 rows: {@code modified.inbox}),
   * OPENING to AMD at the searched revision ({@code modified.inbox}). The *_AMD data is kept for rework.
   * Then "Save successful." and the "rejected" e-mail with the note.
   */
  @Transactional
  public List<UiMessage> rejectAmendment(long openingId, Long expectedRevision, String rejectNote,
      UserContext user) {
    validateRejectNote(rejectNote);
    OpeningWriteContext op = begin(openingId, user);
    long revision = expectedRevision == null ? op.openingRevisionCount() : expectedRevision;
    if (revision != op.openingRevisionCount() || !"SUB".equals(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(MODIFIED_INBOX));
    }
    Integer amd = dao.currentAmendmentNumber(openingId);
    String[] submission = dao.submission(openingId, amd);
    audit.startEvent(AuditEventRequest.forOpening(openingId, "REJ",
        "Opening amendment is rejected, status set back to AMD(amended). Rejection note contents: " + rejectNote,
        user.userId()).withAmendmentNumber(amd).withOpeningStatus("APP"));
    previews.deleteForAmendment(openingId, amd);
    if (dao.touchAmendmentHistory(openingId, amd, user.userId()) <= 0) {
      throw new BusinessRuleException(RuleViolation.error(MODIFIED_INBOX));
    }
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    if (dao.rejectOpening(openingId, revision, user.userId()) <= 0) {
      throw new BusinessRuleException(RuleViolation.error(MODIFIED_INBOX));
    }
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
    Long eventId = dao.lastAuditEventId(openingId);
    List<UiMessage> out = new ArrayList<>(List.of(UiMessage.info(text(SAVE_SUCCESS))));
    out.addAll(mail.decision(openingId, false, submission[0], submission[1], rejectNote, eventId));
    return out;
  }

  /**
   * SUBMIT of an amendment (AMD → SUB): the RESULTS310 port ({@link Ssu310Service#submitAmendment}, same
   * MAINLINE('SUBMIT') path, status check and keyed revision errors). That service also sends legacy's
   * {@code sendSubmitAmendmentEmail} (district, then the submitting user, with the SUB event), so nothing is sent
   * here: sending again would mail every recipient twice.
   */
  @Transactional
  public List<UiMessage> submitAmendment(long openingId, Long expectedRevision, UserContext user) {
    Ssu310ActionResult r = ssu310.submitAmendment(openingId,
        new Ssu310ActionRequest(keyCheck(openingId), expectedRevision), user);
    return new ArrayList<>(r.messages());
  }

  /**
   * ACCEPT of a draft opening: {@code Results201ButtonManager.getAcceptIsEnabled} (system admin, or the user's
   * org unit is the opening's district) enforced here; APP event "Opening is approved." (status APP, no
   * amendment number); CHANGE 'DFT': OPENING to APP with approve date and approver at the searched revision
   * ({@code modified.inbox}). "Save successful.".
   */
  @Transactional
  public List<UiMessage> acceptDraft(long openingId, Long expectedRevision, boolean systemAdmin,
      UserContext user) {
    OpeningWriteContext op = begin(openingId, user);
    if (!systemAdmin) {
      Long district = dao.adminDistrict(openingId);
      if (user.orgUnitNo() == null || !user.orgUnitNo().equals(district)) {
        throw new BusinessRuleException(RuleViolation.error(ACCEPT_DISTRICT));
      }
    }
    long revision = expectedRevision == null ? op.openingRevisionCount() : expectedRevision;
    if (revision != op.openingRevisionCount()) {
      throw new BusinessRuleException(RuleViolation.error(MODIFIED_INBOX));
    }
    requireStatus(op, "DFT");
    audit.startEvent(AuditEventRequest.forOpening(openingId, "APP", "Opening is approved.", user.userId())
        .withOpeningStatus("APP"));
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    if (dao.acceptDraft(openingId, revision, user.userId()) <= 0) {
      throw new BusinessRuleException(RuleViolation.error(MODIFIED_INBOX));
    }
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
    return List.of(UiMessage.info(text(SAVE_SUCCESS)));
  }

  /**
   * REMOVE of a draft opening: DEL event "Opening deleted." then {@code RESULTS_DELETE_OPENING} at the searched
   * revision ({@link OpeningDeleteCascade}; stale: {@code record.modified:RESULTS_201_INBOX_SRCH,REMOVE,OPENING}).
   * Unlike RESULTS301 Delete there is no {@code VERIFY_DELETE} and no approver/district rule (any user with
   * the Delete grant), and the event text is the short one. Stored attachments / map images are removed
   * after the commit. "Delete successful.".
   */
  @Transactional
  public List<UiMessage> removeDraft(long openingId, Long expectedRevision, UserContext user) {
    OpeningWriteContext op = begin(openingId, user);
    requireStatus(op, "DFT");
    audit.startEvent(AuditEventRequest.forOpening(openingId, "DEL", "Opening deleted.", user.userId()));
    long revision = expectedRevision == null ? op.openingRevisionCount() : expectedRevision;
    List<String> keys = deleteCascade.delete(openingId, revision, user);
    for (String key : new LinkedHashSet<>(keys)) {
      if (ObjectKeys.isLegacyGuid(key)) {
        objects.deleteAfterCommit(key);
      } else {
        LOG.warn("Opening {} inbox delete: not removing object with unexpected key {}", openingId, key);
      }
    }
    return List.of(UiMessage.info(text(DELETE_SUCCESS)));
  }

  /** {@code rejectNoteLength} then {@code rejectNoteRequired} (Results201InboxSrchForm "Not Approve"). */
  static void validateRejectNote(String note) {
    List<RuleViolation> v = new ArrayList<>();
    if (note != null && note.length() > REJECT_NOTE_MAX) {
      v.add(RuleViolation.fieldError("rejectReason", "results.web.error.invalid.length", "Reject Note",
          Integer.toString(REJECT_NOTE_MAX)));
    }
    if (note == null || note.isBlank()) {
      v.add(RuleViolation.fieldError("rejectReason", "sil.error.usr.required", "Rejection reason"));
    }
    if (!v.isEmpty()) throw new BusinessRuleException(v);
  }

  /** The inbox has no tombstone: the key-changed test is satisfied by construction; the write fence runs. */
  private OpeningWriteContext begin(long openingId, UserContext user) {
    return writes.begin(openingId, keyCheck(openingId), user);
  }

  static TombstoneKeyCheck keyCheck(long openingId) {
    TombstoneKeys k = TombstoneKeys.ofOpeningId(openingId);
    return new TombstoneKeyCheck(openingId, k, k);
  }

  private static void requireRevision(OpeningWriteContext op, Long expected) {
    if (expected != null && expected != op.openingRevisionCount()) {
      throw new BusinessRuleException(RuleViolation.error(MODIFIED_INBOX));
    }
  }

  private static void requireStatus(OpeningWriteContext op, String status) {
    if (!status.equals(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }
}
