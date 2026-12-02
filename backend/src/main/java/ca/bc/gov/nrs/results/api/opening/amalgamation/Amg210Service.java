package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.AmalgamationApprover;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationView.Buttons;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationView.OpeningRow;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationView.PreApproval;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS210 Amalgamation Submission View / Approval ({@code Results210AmgAppAction}, {@code Results210AmgAppForm},
 * {@code RESULTS_210_AMALG_APP.MAINLINE}; docs/legacy/screens.md "RESULTS210", docs/legacy/plsql-catalog.md
 * "RESULTS_210_AMALG_APP"). Also the {@link AmalgamationApprover} the inbox calls for its row / bulk Approve.
 *
 * <p>Server-side checks added (legacy only greyed buttons or had none): the button's role rule (SYSTEM_ADMIN or the
 * WebADE action); the request must still exist and its new opening still be AMG (legacy APPROVE had no status or
 * revision check); Pre-Approve only when the legacy {@code getIsPreviewVisible} holds (previewer without approve
 * rights, district matches, not pre-approved yet); the Not Approve reason is required (legacy had no check, and its
 * popup was broken) and must fit the audit description.
 */
@Service
public class Amg210Service implements AmalgamationApprover {

  private static final Logger LOG = LoggerFactory.getLogger(Amg210Service.class);

  /** Legacy RESULTS210 Approve / inbox approve text of the new opening's id in the e-mail. */
  static final String APPROVE_NOTE = "The new opening id is ";
  static final String REJECT_NOTE = "Rejection Note: \n";
  /** {@code RESULTS201INBOXSRCHACTION/Not Approve}: the inbox may reuse {@link #reject}. */
  static final String INBOX_NOT_APPROVE = "RESULTS201INBOXSRCHACTION/Not Approve";
  /** RESULTS_AUDIT_EVENT.DESCRIPTION is VARCHAR2(2000); the REJ text is the longer of the two that carry the note. */
  public static final int REJECT_NOTE_MAX = 2000 - AmalgamationEngine.REJECT_PREFIX.length();

  private final AmalgamationDao dao;
  private final AmalgamationEngine engine;
  private final AmalgamationMail mail;
  private final Amg210Access access;
  private final ObjectProvider<InboxPreApproval> preApprovals;
  private final MilestoneRecalc milestones;
  private final AuditService audit;
  private final StoredObjects objects;
  private final boolean deleteChildrenOnApprove;

  public Amg210Service(AmalgamationDao dao, AmalgamationEngine engine, AmalgamationMail mail, Amg210Access access,
      ObjectProvider<InboxPreApproval> preApprovals, MilestoneRecalc milestones, AuditService audit,
      StoredObjects objects,
      @Value("${results.amalgamation.delete-children-on-approve:false}") boolean deleteChildrenOnApprove) {
    this.dao = dao;
    this.engine = engine;
    this.mail = mail;
    this.access = access;
    this.preApprovals = preApprovals;
    this.milestones = milestones;
    this.audit = audit;
    this.objects = objects;
    this.deleteChildrenOnApprove = deleteChildrenOnApprove;
  }

  // ── GET ───────────────────────────────────────────────────────────────

  /**
   * {@code MAINLINE('GET')} for the amalgamation. Legacy entered with an opening id: from the new opening's inbox row
   * the header (district, dates, area) stayed blank, from a child's row it showed that child's dates. The header here
   * is always the new opening's (the branch legacy meant for it).
   */
  @Transactional(readOnly = true)
  public AmalgamationView view(long amalgamationId, UserContext user) {
    Map<String, Object> h = requireHeader(amalgamationId);
    long newOpeningId = ((Number) h.get("NEW_OPENING_ID")).longValue();
    Map<String, String> ms = dao.milestoneInformation(newOpeningId);
    OpeningRow newOpening = new OpeningRow(newOpeningId, dao.grossArea(amalgamationId),
        (String) h.get("ACT_HARV_START_DT"), ms.get("PH"), ms.get("RG"), ms.get("FG"), null);
    Optional<InboxPreApproval.Preview> preview = findPreview(amalgamationId);
    return new AmalgamationView(amalgamationId, newOpeningId, (String) h.get("SUBMITTED_BY"),
        (String) h.get("SUBMISSION_DATE"), (String) h.get("XML_SUBMISSION_IND"), orgUnitNo(h),
        (String) h.get("ORG_UNIT_CODE"), (String) h.get("ORG_UNIT_NAME"), (String) h.get("OPENING_STATUS_CODE"),
        newOpening, dao.children(amalgamationId),
        preview.map(p -> new PreApproval(p.resultsInboxPreviewId(), p.previewerUserid(),
            p.datePreviewed() == null ? null : p.datePreviewed().toLocalDate().toString(), p.previewerComment()))
            .orElse(null),
        buttons(h, preview.isPresent(), user));
  }

  /** {@code Results210AmgAppForm.getApproveIsEnabled / getNotApproveIsEnabled / getIsPreviewVisible}. */
  Buttons buttons(Map<String, Object> header, boolean preApproved, UserContext user) {
    boolean approve = approveEnabled();
    boolean notApprove = access.systemAdmin() || access.can(Amg210Access.NOT_APPROVE);
    boolean preview = !approve && access.preview() && !preApproved
        && user.orgUnitNo() != null && Objects.equals(user.orgUnitNo(), orgUnitNo(header));
    return new Buttons(approve, notApprove, preview);
  }

  private boolean approveEnabled() {
    return access.systemAdmin() || access.can(Amg210Access.APPROVE);
  }

  // ── APPROVE ───────────────────────────────────────────────────────────

  /**
   * {@code handleApprove}: {@code MAINLINE('APPROVE')} ({@code MERGE} for an online request, else
   * {@code APPROVE_XML_SUBMISSION}; then {@code UPDATE_OPENING_MILESTONES(new, user, 'Y')}), then the
   * {@code licenseeAmalgDecisionEmail} ("Approved", "Deleted") and the e-mail flag on the new opening's latest audit
   * event. The spatial agent's {@code amalgamateOpening} JMS message (inbox approvals only in legacy) is not sent:
   * that agent is not part of this application (phase 10).
   */
  @Override
  @Transactional
  public ApprovalOutcome approve(long amalgamationId, UserContext user) {
    if (!(approveEnabled() || access.can(Amg210Access.INBOX_APPROVE))) {
      throw new AccessDeniedException("RESULTS210 Approve");
    }
    Map<String, Object> h = requirePending(amalgamationId);
    long newOpeningId = ((Number) h.get("NEW_OPENING_ID")).longValue();
    List<OpeningRow> list = dao.children(amalgamationId);

    List<String> keys = "N".equals(h.get("XML_SUBMISSION_IND"))
        ? engine.merge(newOpeningId, user)
        : engine.approveXmlSubmission(newOpeningId, user, deleteChildrenOnApprove);
    milestones.updateOpeningMilestones(newOpeningId, user);
    Map<String, Object> tenure = dao.primeTenure(newOpeningId);
    Long eventId = dao.latestAuditEvent(newOpeningId);
    audit.stop();
    deleteObjectsAfterCommit(keys, newOpeningId);

    String submittedBy = (String) h.get("SUBMITTED_BY");
    List<RuleViolation> messages = new ArrayList<>(mail.sendApproval(new AmalgamationMail.Decision(
        Long.toString(newOpeningId), submittedBy, (String) h.get("SUBMISSION_DATE"), "Approved", "Deleted",
        idList(list), (String) tenure.get("FOREST_FILE_ID"), (String) tenure.get("CUTTING_PERMIT_ID"),
        (String) tenure.get("CUT_BLOCK_ID"), APPROVE_NOTE + newOpeningId), eventId));
    messages.add(message(AmalgamationErrors.APPROVAL_SUCCESS));
    messages.add(message(AmalgamationErrors.SAVE_SUCCESS));
    return new ApprovalOutcome(messages);
  }

  // ── NOT APPROVE ───────────────────────────────────────────────────────

  /**
   * {@code handleReject}: {@code MAINLINE('REJECT')}, the decision e-mail ("Rejected", "Updated", the note), then
   * {@code MAINLINE('EMAIL')} for each opening of the list (the flag on its latest audit event, the REJ event).
   * The EMAIL updates run after the commit, once the send succeeded (MailNotifier).
   */
  @Transactional
  public ApprovalOutcome reject(long amalgamationId, String rejectNote, UserContext user) {
    if (!(access.systemAdmin() || access.can(Amg210Access.NOT_APPROVE) || access.can(INBOX_NOT_APPROVE))) {
      throw new AccessDeniedException("RESULTS210 Not Approve");
    }
    validateRejectNote(rejectNote);
    Map<String, Object> h = requirePending(amalgamationId);
    long newOpeningId = ((Number) h.get("NEW_OPENING_ID")).longValue();
    List<OpeningRow> list = dao.children(amalgamationId);

    AmalgamationEngine.RejectOutcome out = engine.reject(newOpeningId, rejectNote, user);
    audit.stop();
    deleteObjectsAfterCommit(out.objectKeys(), newOpeningId);

    List<Long> childEvents = list.stream().map(c -> dao.latestAuditEvent(c.openingId())).toList();
    List<RuleViolation> messages = new ArrayList<>(mail.sendRejection(new AmalgamationMail.Decision(
        Long.toString(newOpeningId), out.submittedByUser(), (String) h.get("SUBMISSION_DATE"), "Rejected",
        "Updated", idList(list), null, null, null, REJECT_NOTE + rejectNote), childEvents));
    messages.add(message(AmalgamationErrors.REJECTION_SUCCESS));
    messages.add(message(AmalgamationErrors.SAVE_SUCCESS));
    return new ApprovalOutcome(messages);
  }

  /** Added server-side: required (legacy none) and within the audit description. */
  static void validateRejectNote(String note) {
    if (note == null || note.isBlank()) {
      throw new BusinessRuleException(RuleViolation.fieldError("rejectNote", AmalgamationErrors.REJECT_NOTE_REQUIRED,
          AmalgamationErrors.REJECT_NOTE_LABEL));
    }
    if (note.length() > REJECT_NOTE_MAX) {
      throw new BusinessRuleException(RuleViolation.fieldError("rejectNote", AmalgamationErrors.REJECT_NOTE_LENGTH,
          Integer.toString(REJECT_NOTE_MAX)));
    }
  }

  // ── PRE-APPROVE ───────────────────────────────────────────────────────

  /**
   * {@code handlePreApprove}: {@code RESULTS_INBOX_PREVIEW_PKG.MAINLINE('SAVE')} keyed by the amalgamation, then a
   * fresh GET. Only when the legacy button was visible ({@code getIsPreviewVisible}).
   */
  @Transactional
  public AmalgamationView preApprove(long amalgamationId, String comment, UserContext user) {
    Map<String, Object> h = requirePending(amalgamationId);
    PreviewKey key = PreviewKey.amalgamation(amalgamationId);
    boolean preApproved = findPreview(amalgamationId).isPresent();
    if (approveEnabled() || !access.preview()) {
      throw new AccessDeniedException("RESULTS210 Pre-Approve: approvers approve");
    }
    if (user.orgUnitNo() == null || !Objects.equals(user.orgUnitNo(), orgUnitNo(h))) {
      throw new AccessDeniedException("RESULTS210 Pre-Approve: another district");
    }
    if (preApproved) {
      throw new BusinessRuleException(RuleViolation.error(AmalgamationErrors.ALREADY_PREAPPROVED));
    }
    preApprovals.getObject().preApprove(key, comment, user);
    return view(amalgamationId, user);
  }

  // ── helpers ───────────────────────────────────────────────────────────

  private Map<String, Object> requireHeader(long amalgamationId) {
    Map<String, Object> h = dao.header(amalgamationId);
    if (h == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return h;
  }

  /** The request still exists and its new opening is still AMG (added: legacy did not check). */
  private Map<String, Object> requirePending(long amalgamationId) {
    Map<String, Object> h = requireHeader(amalgamationId);
    if (!"AMG".equals(h.get("OPENING_STATUS_CODE"))) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
    return h;
  }

  private Optional<InboxPreApproval.Preview> findPreview(long amalgamationId) {
    InboxPreApproval p = preApprovals.getIfAvailable();
    return p == null ? Optional.empty() : p.find(PreviewKey.amalgamation(amalgamationId));
  }

  private void deleteObjectsAfterCommit(List<String> keys, long newOpeningId) {
    for (String key : new LinkedHashSet<>(keys)) {
      if (key == null || key.isBlank()) continue;
      if (ObjectKeys.isLegacyGuid(key)) {
        objects.deleteAfterCommit(key);
      } else {
        LOG.warn("Amalgamation of opening {}: not removing object with unexpected key {}", newOpeningId, key);
      }
    }
  }

  /** {@code getOpeningIdList}: the list's opening ids joined with ", ". */
  static String idList(List<OpeningRow> list) {
    return list.stream().map(r -> Long.toString(r.openingId())).collect(Collectors.joining(", "));
  }

  private static Long orgUnitNo(Map<String, Object> h) {
    Object v = h.get("ORG_UNIT_NO");
    return v == null ? null : ((Number) v).longValue();
  }

  private static RuleViolation message(String key) {
    return new RuleViolation(key, List.of(), RuleViolation.Severity.MESSAGE, null);
  }
}
