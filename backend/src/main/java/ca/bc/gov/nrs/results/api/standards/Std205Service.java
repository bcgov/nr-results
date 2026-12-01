package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS205 Standards Proposal, inbox entry (Results505StdsProposalAction on {@code /results205StdsProposalAction}
 * with callingScreen {@code /results201InboxSrchAction}; docs/legacy/screens.md "RESULTS205 Standards Proposal").
 * The RESULTS501 entry (Copy / Save of the dates) belongs to the standards admin screens (phase 10).
 *
 * <p>Pre-Approve fixes the legacy defect that made it unusable: the page opened {@code confirmPreApprove.jsp} with
 * {@code window.showModalDialog}, which no current browser supports, and the target form had no
 * {@code previewComment} field. Here the comment is a request field and the rules are enforced server-side.
 */
@Service
public class Std205Service {

  public static final String SCREEN = "RESULTS205STDSPROPOSALACTION";
  static final String FSP_AMD_NUM_ACTION = "RESULTS_FSP_AMD_NUM";
  public static final String PRE_APPROVE_REFUSED = "results.standards.preapprove.notAllowed";

  private final StandardsRegimeReader reader;
  private final StandardsRegimeDecisions decisions;
  private final StandardsRegimeDao dao;
  private final ObjectStore store;
  private final WebadeActions webade;
  private final MessageSource messages;
  private final ObjectProvider<InboxPreApproval> preApprovals;

  public Std205Service(StandardsRegimeReader reader, StandardsRegimeDecisions decisions, StandardsRegimeDao dao,
      ObjectStore store, WebadeActions webade, MessageSource messages, ObjectProvider<InboxPreApproval> preApprovals) {
    this.reader = reader;
    this.decisions = decisions;
    this.dao = dao;
    this.store = store;
    this.webade = webade;
    this.messages = messages;
    this.preApprovals = preApprovals;
  }

  /** The signed-in caller: token roles and their WebADE grants. */
  public Caller caller(UserContext user) {
    var roles = RequestUtil.getCanonicalRoles();
    return new Caller(user, roles, a -> webade.canPerform(roles, a));
  }

  /** Screen entry and the layer tabs (handleGet). */
  @Transactional(readOnly = true)
  public Std205Screen screen(long regimeId, String layerCode, Caller caller) {
    StandardsRegimeView view = reader.read(regimeId, layerCode, caller.canPerform().test(FSP_AMD_NUM_ACTION));
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, StandardsRegimeButtons.Regime.of(view));
    boolean submitted = StandardsRegimeButtons.STATUS_SUBMITTED.equals(view.header().standardsRegimeStatusCode());
    Std205Screen.Buttons buttons = new Std205Screen.Buttons(b.approveVisible(), b.approveEnabled(),
        b.previewVisible(), b.rejectEnabled(), submitted, true);
    InboxPreApproval rip = preApprovals.getIfAvailable();
    InboxPreApproval.Preview preview = rip == null ? null
        : rip.find(PreviewKey.standards(regimeId)).orElse(null);
    return new Std205Screen(view, buttons, preview);
  }

  /** Approve (handleApprove): the edited dates are validated, then APPROVE with the revision the screen showed. */
  @Transactional
  public Std205Requests.Result approve(long regimeId, Std205Requests.Decision req, Caller caller) {
    StandardsRegimeDates.validate(req.effectiveDate(), req.expiryDate());
    ApprovalOutcome out = decisions.approve(regimeId, decision(req, "APPROVE"), caller);
    return new Std205Requests.Result(texts(out.messages()), screen(regimeId, null, caller));
  }

  /** Not Approve (handleReject). */
  @Transactional
  public Std205Requests.Result notApprove(long regimeId, Std205Requests.Decision req, Caller caller) {
    StandardsRegimeDates.validate(req.effectiveDate(), req.expiryDate());
    ApprovalOutcome out = decisions.reject(regimeId, decision(req, "REJECT"), caller);
    return new Std205Requests.Result(texts(out.messages()), screen(regimeId, null, caller));
  }

  /**
   * Pre-Approve (handlePreApprove): {@code isPreviewVisible} enforced, then RESULTS_INBOX_PREVIEW_PKG SAVE (ADD) with
   * the comment; no message, the screen is re-read.
   */
  @Transactional
  public Std205Requests.Result preApprove(long regimeId, Std205Requests.PreApprove req, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, facts.regime());
    if (!b.previewVisible()) throw new BusinessRuleException(RuleViolation.error(PRE_APPROVE_REFUSED));
    InboxPreApproval rip = preApprovals.getIfAvailable();
    if (rip == null) throw new IllegalStateException("Pre-approval service unavailable");
    rip.preApprove(PreviewKey.standards(regimeId), req == null ? null : req.previewerComment(), caller.user());
    return new Std205Requests.Result(List.of(), screen(regimeId, null, caller));
  }

  /** An attachment to stream (handleViewAttachment): {@code attachment; filename="<name>"}. */
  public record Content(String fileName, String contentType, InputStream stream) {
  }

  /** View (attachment): the object under the row's GUID. */
  @Transactional(readOnly = true)
  public Content attachment(long regimeId, long attachId) {
    StandardsRegimeDao.AttachmentRow row = dao.attachments(regimeId).stream()
        .filter(a -> a.attachId() == attachId).findFirst()
        .orElseThrow(() -> new EntityNotFoundException(StandardsRegimeView.Attachment.class, "attachId",
            Long.toString(attachId)));
    String type = MediaTypeFactory.getMediaType(row.name()).map(MediaType::toString)
        .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE);
    return new Content(row.name(), type, store.get(row.guid()));
  }

  private static StandardsRegimeDecisions.Decision decision(Std205Requests.Decision req, String proc) {
    if (req == null || req.revisionCount() == null) {
      throw new BusinessRuleException(RevisionCheck.modified(StandardsRegimeDecisions.PKG, proc,
          StandardsRegimeDecisions.TABLE));
    }
    return new StandardsRegimeDecisions.Decision(trim(req.effectiveDate()), trim(req.expiryDate()),
        req.rejectNote() == null ? "" : req.rejectNote(), req.revisionCount());
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }

  private List<String> texts(List<RuleViolation> rules) {
    return rules.stream().map(r -> messages.getMessage(r.key(), r.args().toArray(), r.key(), Locale.CANADA))
        .toList();
  }
}
