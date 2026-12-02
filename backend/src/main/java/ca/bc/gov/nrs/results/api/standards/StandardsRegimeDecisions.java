package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.StandardsApprover;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Header;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS_505_STDS_PROPOSAL.APPROVE / REJECT in Java (docs/legacy/plsql-catalog.md "RESULTS_505_STDS_PROPOSAL.APPROVE",
 * ".REJECT"), with the legacy Java checks around them ({@code StandardsButtonManager}) and the
 * {@code standardsProposalEmail} decision e-mail to the submitter (Results505StdsProposalAction.sendEmail,
 * Results201InboxSrchAction.sendStandardsEmail).
 *
 * <p>Implements the inbox contract {@link StandardsApprover}. Runs in the caller's transaction; a revision conflict
 * throws (register R7), which rolls back the audit event written before the update, as Java's rollback did.
 */
@Service
public class StandardsRegimeDecisions implements StandardsApprover {

  private static final Logger LOG = LoggerFactory.getLogger(StandardsRegimeDecisions.class);

  static final String PKG = "RESULTS_505_STDS_PROPOSAL";
  static final String TABLE = "STANDARDS_REGIME";
  static final String TEMPLATE = "standardsProposalEmail";
  public static final String SAVE_SUCCESS = "results.web.warning.save.success";
  /** Carries a resolved mail notice ({@link MailNotifier} warnings) as a rule message. */
  public static final String MAIL_NOTICE = "results.standards.mail.notice";
  public static final String APPROVE_REFUSED = "results.standards.approve.notAllowed";
  public static final String REJECT_REFUSED = "results.standards.reject.notAllowed";
  public static final String SUBMIT_REFUSED = "results.standards.submit.notAllowed";
  public static final String SUBMIT_SUCCESS = "results.web.warning.submit.success";
  public static final String REJECT_NOTE_LABEL = "Rejection Note";
  /** RESULTS_AUDIT_EVENT.DESCRIPTION is VARCHAR2(2000) (legacy overflowed into "unexpected"; register: fixed). */
  static final int AUDIT_DESCRIPTION_MAX = 2000;

  /** What the decision was made with: the screen's dates, note and revision (RESULTS205), or the database's. */
  public record Decision(String effectiveDate, String expiryDate, String rejectNote, long revisionCount) {
  }

  private final StandardsRegimeDao dao;
  private final StandardsRegimeReader reader;
  private final AuditService audit;
  private final WebadeActions webade;
  private final ObjectProvider<MailNotifier> mail;

  public StandardsRegimeDecisions(StandardsRegimeDao dao, StandardsRegimeReader reader, AuditService audit,
      WebadeActions webade, ObjectProvider<MailNotifier> mail) {
    this.dao = dao;
    this.reader = reader;
    this.audit = audit;
    this.webade = webade;
    this.mail = mail;
  }

  /** The signed-in caller (roles from the token), for the inbox entry point. */
  Caller currentCaller(UserContext user) {
    var roles = RequestUtil.getCanonicalRoles();
    return new Caller(user, roles, a -> webade.canPerform(roles, a));
  }

  /**
   * Inbox Approve / Approve Selected (Results201InboxSrchAction.handleStandardsApprove): re-reads the regime and
   * approves it with the stored dates and revision. A regime that is no longer SUB is skipped with no message, as
   * legacy did (one inbox row per client, so Approve Selected can meet the same regime twice).
   */
  @Override
  @Transactional
  public ApprovalOutcome approve(long standardsRegimeId, UserContext user) {
    Header h = reader.header(standardsRegimeId);
    if (!StandardsRegimeButtons.STATUS_SUBMITTED.equals(h.standardsRegimeStatusCode())) {
      return ApprovalOutcome.none();
    }
    return approve(standardsRegimeId, new Decision(h.effectiveDate(), h.expiryDate(), null, h.revisionCount()),
        currentCaller(user));
  }

  /**
   * Inbox Not Approve (Results201InboxSrchAction.handleStandardsReject): re-reads the regime and rejects it with the
   * stored dates and revision and the inbox's reject note. A regime that is no longer SUB is skipped with no message,
   * as legacy did (one inbox row per client).
   */
  @Transactional
  public ApprovalOutcome reject(long standardsRegimeId, String rejectNote, UserContext user) {
    Header h = reader.header(standardsRegimeId);
    if (!StandardsRegimeButtons.STATUS_SUBMITTED.equals(h.standardsRegimeStatusCode())) {
      return ApprovalOutcome.none();
    }
    return reject(standardsRegimeId, new Decision(h.effectiveDate(), h.expiryDate(), rejectNote, h.revisionCount()),
        currentCaller(user));
  }

  /**
   * Approve with the given decision (RESULTS205 passes its edited dates and the revision it showed). Checks
   * {@code getApproveEnabled} minus the button grant (the endpoint gates that): status SUB, and sysadmin or
   * approval with {@code getEnableSave}.
   */
  @Transactional
  public ApprovalOutcome approve(long regimeId, Decision d, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(Std205Service.SCREEN, caller, facts.regime());
    if (!b.approveAllowed()) throw new BusinessRuleException(RuleViolation.error(APPROVE_REFUSED));

    Header h = facts.header();
    String userId = caller.user().userId();
    Map<String, Object> before = lockOrModified(regimeId, "APPROVE");
    // Step 1: the APP event, USER_ID = the submitter (the e-mail recipient), regime status APP.
    AuditContext event = audit.startEvent(new AuditEventRequest(null, regimeId, null, "APP", "Standard is approved.",
        "N", h.submittedByUserId(), null, null, null, "APP", false, userId));
    RevisionCheck.requireOneRow(
        dao.approve(regimeId, d.effectiveDate(), d.expiryDate(), d.revisionCount(), userId),
        RevisionCheck.modified(PKG, "APPROVE", TABLE));
    audit.record(TABLE, "U", before, dao.readRow(regimeId));
    dao.deletePreApprovals(regimeId);

    // The e-mail is filled from the regime as re-read after the approval (205 handleGet then sendEmail): the
    // reject note is cleared by APPROVE. Legacy's inbox sent the stale pre-approval note (fixed, see report).
    List<RuleViolation> out = new ArrayList<>();
    out.add(new RuleViolation(SAVE_SUCCESS, List.of(), RuleViolation.Severity.MESSAGE, null));
    out.addAll(sendDecisionMail(h, "approved", "", userId, event.eventId()));
    return new ApprovalOutcome(out);
  }

  /**
   * RESULTS205 Not Approve (handleReject): validator "Rejection Note is mandatory.", {@code getRejectEnabled} minus
   * the button grant, then REJECT: audit REJ, status DFT with the note and dates, pre-approvals deleted, e-mail
   * "rejected".
   */
  @Transactional
  public ApprovalOutcome reject(long regimeId, Decision d, Caller caller) {
    RuleViolation required = LegacyValidators.required("rejectNote", d.rejectNote(), REJECT_NOTE_LABEL);
    if (required != null) throw new BusinessRuleException(required);
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(Std205Service.SCREEN, caller, facts.regime());
    if (!b.rejectAllowed()) throw new BusinessRuleException(RuleViolation.error(REJECT_REFUSED));
    if (d.rejectNote().length() > 2000) {
      throw new BusinessRuleException(RuleViolation.fieldError("rejectNote", "results.web.error.invalid.length",
          REJECT_NOTE_LABEL, "2000"));
    }

    Header h = facts.header();
    String userId = caller.user().userId();
    Map<String, Object> before = lockOrModified(regimeId, "REJECT");
    String description = truncate("Standard proposed is rejected. Rejection note contents: " + d.rejectNote(),
        AUDIT_DESCRIPTION_MAX);
    // Legacy passed 'DFT' as the *opening* status, so the regime status (SUB) was looked up: left null here.
    AuditContext event = audit.startEvent(new AuditEventRequest(null, regimeId, null, "REJ", description, "N",
        h.submittedByUserId(), null, null, "DFT", null, false, userId));
    RevisionCheck.requireOneRow(
        dao.reject(regimeId, d.effectiveDate(), d.expiryDate(), d.rejectNote(), d.revisionCount(), userId),
        RevisionCheck.modified(PKG, "REJECT", TABLE));
    audit.record(TABLE, "U", before, dao.readRow(regimeId));
    dao.deletePreApprovals(regimeId);

    List<RuleViolation> out = new ArrayList<>();
    out.add(new RuleViolation(SAVE_SUCCESS, List.of(), RuleViolation.Severity.MESSAGE, null));
    out.addAll(sendDecisionMail(h, "rejected", d.rejectNote(), userId, event.eventId()));
    return new ApprovalOutcome(out);
  }

  /**
   * Inbox Submit on a DFT Standards row (Results201InboxSrchAction.handleSubmitStandards): re-reads the regime and
   * submits it with the stored revision. Legacy checked only the inbox's Submit grant; the RESULTS505 Submit rules
   * are enforced here too (S-items).
   */
  @Transactional
  public ApprovalOutcome submit(long standardsRegimeId, UserContext user) {
    return submit(standardsRegimeId, null, currentCaller(user));
  }

  /**
   * RESULTS505 Submit ({@code RESULTS_505_STDS_PROPOSAL.SUBMIT}; screens.md S505 section 6): {@code getEnableSubmit}
   * (the Submit grant, status DFT, {@code getEnableSaveNonFsp}, a layer record), then audit SUB "Standard is
   * submitted for review." and status SUB with the submitter, revision-checked. "Submit successful.".
   *
   * @param revisionCount the revision the screen showed; null uses the stored one (inbox)
   */
  @Transactional
  public ApprovalOutcome submit(long regimeId, Long revisionCount, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(Std505Service.SCREEN, caller, facts.regime());
    StandardsRegimeView.Layers layers = dao.layers(regimeId);
    boolean layerPresent = layers.singleId() != null || layers.multi();
    if (!b.enableSubmit(layerPresent)) throw new BusinessRuleException(RuleViolation.error(SUBMIT_REFUSED));
    long rc = revisionCount == null ? facts.header().revisionCount() : revisionCount;
    String userId = caller.user().userId();
    Map<String, Object> before = lockOrModified(regimeId, "SUBMIT");
    audit.startEvent(new AuditEventRequest(null, regimeId, null, "SUB", "Standard is submitted for review.", "N",
        null, null, null, null, "SUB", false, userId));
    RevisionCheck.requireOneRow(dao.submit(regimeId, rc, userId), RevisionCheck.modified(PKG, "SUBMIT", TABLE));
    audit.record(TABLE, "U", before, dao.readRow(regimeId));
    return new ApprovalOutcome(List.of(new RuleViolation(SUBMIT_SUCCESS, List.of(), RuleViolation.Severity.MESSAGE,
        null)));
  }

  private Map<String, Object> lockOrModified(long regimeId, String proc) {
    Map<String, Object> row = dao.lockRow(regimeId);
    if (row == null) throw new BusinessRuleException(RevisionCheck.modified(PKG, proc, TABLE));
    return row;
  }

  /**
   * {@code sendEmail}: standardsProposalEmail to the submitter, with STANDARDS_ID, STANDARDS_NAME,
   * APPROVED_REJECTED, DISTRICT_MANAGER (the approver's user id) and REJECT_NOTE; the outcome is written to the
   * audit event. Returns the legacy confirmation warnings (e.g. address not found).
   */
  List<RuleViolation> sendDecisionMail(Header h, String decision, String rejectNote, String approver,
      long auditEventId) {
    Map<String, String> values = new LinkedHashMap<>();
    values.put("STANDARDS_ID", String.valueOf(h.standardsRegimeId()));
    values.put("STANDARDS_NAME", h.standardsRegimeName());
    values.put("APPROVED_REJECTED", decision);
    values.put("DISTRICT_MANAGER", approver);
    values.put("REJECT_NOTE", rejectNote == null ? "" : rejectNote);
    MailNotifier notifier = mail.getIfAvailable();
    if (notifier == null) {
      LOG.warn("No mail notifier: standards {} {} e-mail to {} not sent", h.standardsRegimeId(), decision,
          h.submittedByUserId());
      return List.of();
    }
    List<UiMessage> notes = notifier.toUser(h.submittedByUserId(), TEMPLATE, values, auditEventId);
    return notes.stream()
        .map(m -> new RuleViolation(MAIL_NOTICE, List.of(m.text()),
            m.kind() == UiMessage.Kind.ERROR ? RuleViolation.Severity.WARNING : RuleViolation.Severity.MESSAGE, null))
        .toList();
  }

  private static String truncate(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }
}
