package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * {@code Results210AmgAppAction.sendEmail}: the {@code licenseeAmalgDecisionEmail} to the submitter through
 * {@link MailNotifier#toUser} (legacy {@code EmailNotification.sendEmailToUser}), which writes the outcome to the
 * given audit event after the send, and, on reject, the per-opening {@code MAINLINE('EMAIL')} flag update once the
 * send succeeded (legacy branched on the boolean; it now runs after commit in its own transaction).
 */
@Component
public class AmalgamationMail {

  /** Legacy template base name (nr-results {@code webapp/templates/licenseeAmalgDecisionEmail.txt}). */
  public static final String TEMPLATE = "licenseeAmalgDecisionEmail";

  private final MailNotifier notifier;
  private final AuditService audit;

  public AmalgamationMail(MailNotifier notifier, AuditService audit) {
    this.notifier = notifier;
    this.audit = audit;
  }

  /**
   * The decision e-mail's values ({@code sendEmail} keys, without the {@code ${}} wrapper).
   *
   * @param approvedOrRejected "Approved" / "Rejected"
   * @param updatedOrDeleted   "Deleted" / "Updated" (legacy passed it; the template has no placeholder for it)
   * @param openingIdList      the list's opening ids joined with ", "
   * @param note               "The new opening id is N" / "Rejection Note: \n&lt;note&gt;"
   */
  public record Decision(String newOpeningId, String submittedBy, String submissionDate, String approvedOrRejected,
      String updatedOrDeleted, String openingIdList, String licence, String cuttingPermit, String cutBlock,
      String note) {}

  static Map<String, String> values(Decision d) {
    Map<String, String> v = new HashMap<>();
    v.put("OPENING_ID", nv(d.newOpeningId()));
    v.put("SUBMITTER", nv(d.submittedBy()));
    v.put("SUBMISSION_DATE", nv(d.submissionDate()));
    v.put("APPROVED_REJECTED", nv(d.approvedOrRejected()));
    v.put("UPDATED_DELETED", nv(d.updatedOrDeleted()));
    v.put("OPENING_ID_LIST", nv(d.openingIdList()));
    v.put("LICENSE", nv(d.licence()));
    v.put("CUTTING-PERMIT", nv(d.cuttingPermit()));
    v.put("BLOCK", nv(d.cutBlock()));
    v.put("REJECT_NOTE", nv(d.note()));
    return v;
  }

  /** Approve: the e-mail, its outcome on the new opening's latest audit event. Returns the legacy warnings. */
  public List<RuleViolation> sendApproval(Decision d, Long auditEventId) {
    return toRules(notifier.toUser(d.submittedBy(), TEMPLATE, values(d), auditEventId));
  }

  /**
   * Not Approve: the e-mail (REJECT set no audit event id, so legacy's own update was skipped), then, when it went
   * out, {@code SET_EMAIL_SENT_IND(event, submitter, 'Y')} on each listed opening's latest event (the REJ event).
   * When it did not go out those events keep the 'N' they were created with, as legacy's 'N' update left them.
   */
  public List<RuleViolation> sendRejection(Decision d, List<Long> childAuditEventIds) {
    List<Long> events = new java.util.ArrayList<>(childAuditEventIds);
    String submitter = d.submittedBy();
    return toRules(notifier.toUser(submitter, TEMPLATE, values(d), null, sent -> {
      if (!Boolean.TRUE.equals(sent)) return;
      for (Long e : events) {
        if (e != null) audit.setEmailSentInd(e, "Y", submitter);
      }
    }));
  }

  /** The notifier's already-resolved text, carried as a MESSAGE whose key is the text (resolves to itself). */
  private static List<RuleViolation> toRules(List<UiMessage> messages) {
    return messages.stream().map(m -> new RuleViolation(m.text(), List.of(),
        m.kind() == UiMessage.Kind.ERROR ? RuleViolation.Severity.WARNING : RuleViolation.Severity.MESSAGE, null))
        .toList();
  }

  private static String nv(String s) {
    return s == null ? "" : s;
  }
}
