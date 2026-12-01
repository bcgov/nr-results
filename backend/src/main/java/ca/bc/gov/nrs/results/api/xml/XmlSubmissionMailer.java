package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.notification.MailMessage;
import ca.bc.gov.nrs.results.api.notification.ResultsMailer;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The submitter e-mail on completion (docs/legacy/esf-submissions.md §13). ESF composed and sent it from the status
 * message (NOTIFY_NOW for ACC/PTL/REJ) to {@code esf:emailAddress}; its template is not in any repo (Q9), so this
 * uses the new template {@code mail/xmlSubmissionOutcomeEmail.txt} (docs/notifications.md). Recipient: the file's
 * {@code esf:emailAddress}, else the uploader's token e-mail. Sent through {@link ResultsMailer}, so the kill switch
 * {@code results.mail.send-enabled} applies; a failure is only logged.
 */
@Component
public class XmlSubmissionMailer {

  public static final String TEMPLATE = "xmlSubmissionOutcomeEmail";
  private static final Pattern HELP = Pattern.compile("%helpURL:[^%]*:([^:%]*)%");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  private final ResultsMailer mailer;
  private final String appUrl;

  public XmlSubmissionMailer(ResultsMailer mailer, @Value("${results.mail.app-url:}") String appUrl) {
    this.mailer = mailer;
    this.appUrl = appUrl == null ? "" : appUrl.trim().replaceAll("/+$", "");
  }

  /** Queues the outcome e-mail for a final status; false when there is no address. */
  public boolean sendOutcome(XmlSubmissionRecord r, XmlSubmissionOutcome o) {
    String to = r.contactEmail() != null && !r.contactEmail().isBlank() ? r.contactEmail() : r.submitterEmail();
    if (to == null || to.isBlank()) return false;
    Map<String, String> v = new LinkedHashMap<>();
    v.put("TO_RECIPIENT", r.submitterName() == null || r.submitterName().isBlank() ? to : r.submitterName());
    v.put("SUBMISSION_ID", String.valueOf(r.submissionId()));
    v.put("FILE_NAME", nz(r.fileName()));
    v.put("SUBMITTER", nz(r.submittedBy()));
    v.put("SUBMISSION_DATE", r.submittedAt() == null ? "" : DATE.format(r.submittedAt().atZone(ZoneId.of("America/Vancouver"))));
    v.put("STATUS", o.status().esfText() + " (" + o.status().name() + ")");
    v.put("VALIDATION_ONLY", r.validationOnly() ? "Yes" : "No");
    v.put("OUTCOME", plain(o.statusText()));
    v.put("LINK", appUrl + "/submission/xml/" + r.submissionId());
    mailer.sendAfterCommit(new MailMessage(TEMPLATE, List.of(to.trim()), List.of(), v));
    return true;
  }

  /** The status text for a plain-text e-mail: each {@code %helpURL:page:label%} token becomes its label. */
  static String plain(String text) {
    if (text == null) return "";
    Matcher m = HELP.matcher(text);
    return m.replaceAll(mr -> Matcher.quoteReplacement(mr.group(1)));
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
