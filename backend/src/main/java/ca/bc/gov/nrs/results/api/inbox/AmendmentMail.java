package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailOpenings.OpeningMailFacts;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The amendment e-mails of {@code Results201InboxSrchAction} (docs/legacy/screens.md "RESULTS201", Submit and
 * Approve / Not Approve): {@code sendAmendmentEmail} (template {@code licenseeAmendDecisionEmail} to the
 * submitter, audit event e-mail flag) and {@code sendSubmitAmendmentEmail} ({@code districtAmendSubmitEmail}
 * to the district inbox, {@code licenseeAmendSubmitEmail} to the submitting user). Each returns the legacy
 * confirmation warnings (missing address); the mail itself is sent after the commit.
 */
@Component
public class AmendmentMail {

  static final String DECISION = "licenseeAmendDecisionEmail";

  private final MailNotifier mail;

  public AmendmentMail(MailNotifier mail) {
    this.mail = mail;
  }

  /**
   * {@code sendAmendmentEmail(..., "approved" | "rejected")}: OPENING_STATUS APP or AMD; SUBMITTER and
   * SUBMISSION_DATE from the inbox row (the amendment's submitter and submit date); REJECT_NOTE the reject
   * reason ("" on approve).
   */
  public List<UiMessage> decision(long openingId, boolean approved, String submitter, String submitDate,
      String rejectNote, Long auditEventId) {
    OpeningMailFacts f = mail.openingFacts(openingId);
    Map<String, String> v = new LinkedHashMap<>();
    v.put("OPENING_ID", Long.toString(openingId));
    v.put("OPENING_STATUS", approved ? "APP" : "AMD");
    v.put("SUBMITTER", submitter);
    v.put("SUBMISSION_DATE", submitDate);
    v.put("APPROVED_REJECTED", approved ? "approved" : "rejected");
    v.put("REJECT_NOTE", rejectNote == null ? "" : rejectNote);
    v.put("LICENSE", f.forestFileId());
    v.put("CUTTING-PERMIT", f.cuttingPermitId());
    v.put("BLOCK", f.cutBlockId());
    v.put("LINK", mail.openingHistoryLink(openingId));
    return mail.toUser(submitter, DECISION, v, auditEventId);
  }
}
