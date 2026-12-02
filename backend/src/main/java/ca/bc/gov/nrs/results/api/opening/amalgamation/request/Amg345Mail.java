package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * {@code Results345OpenAmalgAction.sendEmailNotification} (:437-452): {@code licenseeAmalgSubmitEmail} to the
 * submitting user (outcome on the new opening's latest audit event) and {@code districtAmalgSubmitEmail} to the
 * district, both with OPENING_ID (the new opening), SUBMITTER, SUBMISSION_DATE (today, yyyy-MM-dd) and OPENING_ID_LIST
 * (legacy's "primary,id1,...," with its trailing comma). Sent after the commit by {@link MailNotifier}.
 */
@Component
public class Amg345Mail {

  public static final String USER_TEMPLATE = "licenseeAmalgSubmitEmail";
  public static final String DISTRICT_TEMPLATE = "districtAmalgSubmitEmail";

  private final MailNotifier notifier;

  public Amg345Mail(MailNotifier notifier) {
    this.notifier = notifier;
  }

  /** The legacy warnings (missing user / district address), user e-mail first. */
  public List<UiMessage> submitted(long newOpeningId, String submitter, String openingIdList, Long districtNo,
      Long auditEventId) {
    Map<String, String> values = new HashMap<>();
    values.put("OPENING_ID", Long.toString(newOpeningId));
    values.put("SUBMITTER", submitter == null ? "" : submitter);
    values.put("SUBMISSION_DATE", notifier.today());
    values.put("OPENING_ID_LIST", openingIdList);
    List<UiMessage> out = new ArrayList<>(notifier.toUser(submitter, USER_TEMPLATE, values, auditEventId));
    out.addAll(notifier.toDistrict(districtNo, DISTRICT_TEMPLATE, values));
    return out;
  }
}
