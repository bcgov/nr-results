package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailRecipients;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The RESULTS108 e-mails ({@code Results108FRPAAppAction.sendSubmissionEmailNotification}, {@code
 * sendApproveOrRejectEmail}, {@code handleDelete}; inbox {@code sendReliefEmail}), sent through
 * {@link MailNotifier} after the commit. Returns the legacy confirmation warnings (missing addresses).
 *
 * <p>Register M3 (Fix): legacy keyed the opening id as {@code "${OPENING_ID} "} (trailing space) in the submit and
 * delete mails, so it was never substituted; and the delete mail passed no licence / CP / block although its
 * template prints them. Both are filled here.
 */
@Component
public class ReliefMail {

  static final String LICENSEE_SUBMIT = "licenseeFrpaSubmitEmail";
  static final String DISTRICT_SUBMIT = "districtFrpaSubmitEmail";
  static final String HQ_SUBMIT = "hqFrpaSubmitEmail";
  static final String LICENSEE_DECISION = "licenseeFrpaDecisionEmail";
  static final String HQ_DECISION = "hqFrpaDecisionEmail";
  static final String FPR_DECISION = "fprFrpaDecisionEmail";
  static final String HQ_DELETE = "hqFrpaDeleteEmail";

  public static final String APPROVED = "Approved";
  public static final String REJECTED = "Rejected";

  private final MailNotifier mail;
  private final MailRecipients recipients;

  public ReliefMail(MailNotifier mail, MailRecipients recipients) {
    this.mail = mail;
    this.recipients = recipients;
  }

  /**
   * Submit: {@code licenseeFrpaSubmitEmail} to the submitter (legacy {@code bean.p_userid}, i.e. the user; the SUB
   * audit event, if any, records the outcome), {@code districtFrpaSubmitEmail} to the opening's district and
   * {@code hqFrpaSubmitEmail} to HQ (1617).
   */
  public List<UiMessage> submitted(long openingId, TombstoneKeys keys, Long orgUnitNo, Frpa108Dao.AppRow app,
      Long auditEventId, UserContext user) {
    Map<String, String> v = common(openingId, keys, orgUnitNo, app);
    v.put("SUBMITTER", app.submittedByUserid());
    v.put("SUBMISSION_DATE", app.submittedDate());
    List<UiMessage> out = new ArrayList<>(mail.toUser(user.userId(), LICENSEE_SUBMIT, v, auditEventId));
    out.addAll(mail.toDistrict(orgUnitNo, DISTRICT_SUBMIT, v));
    out.addAll(mail.toHq(HQ_SUBMIT, v));
    return out;
  }

  /**
   * Approve / Not Approve: {@code licenseeFrpaDecisionEmail} to the submitter (with the audit event of the
   * approval), {@code hqFrpaDecisionEmail} to HQ, and on an approval of an obligation-relief application
   * {@code fprFrpaDecisionEmail} to FPB (1610).
   */
  public List<UiMessage> decision(long openingId, TombstoneKeys keys, Long orgUnitNo, Frpa108Dao.AppRow app,
      String approvedRejected, Long auditEventId) {
    Map<String, String> v = common(openingId, keys, orgUnitNo, app);
    v.put("SUBMITTER", app.submittedByUserid());
    v.put("SUBMISSION_DATE", app.submittedDate());
    v.put("APPROVED_REJECTED", approvedRejected);
    v.put("REJECT_NOTE", app.rejectComment());
    List<UiMessage> out = new ArrayList<>(
        mail.toUser(app.submittedByUserid(), LICENSEE_DECISION, v, auditEventId));
    out.addAll(mail.toHq(HQ_DECISION, v));
    if (APPROVED.equals(approvedRejected) && "Y".equalsIgnoreCase(app.obligationReliefInd())) {
      out.addAll(mail.toFpr(FPR_DECISION, v));
    }
    return out;
  }

  /** Delete: {@code hqFrpaDeleteEmail}, sent to the opening's district (despite its name), as legacy. */
  public List<UiMessage> deleted(long openingId, TombstoneKeys keys, Long orgUnitNo, Frpa108Dao.AppRow app) {
    return mail.toDistrict(orgUnitNo, HQ_DELETE, common(openingId, keys, orgUnitNo, app));
  }

  /** The 108 screen for the opening ({@code ${LINK}}; legacy linked results108FRPAAppAction.do?p_opening_id=). */
  public String link(long openingId) {
    return mail.appUrl() + "/submission/frpa-108?openingId=" + openingId;
  }

  private Map<String, String> common(long openingId, TombstoneKeys keys, Long orgUnitNo, Frpa108Dao.AppRow app) {
    Map<String, String> v = new LinkedHashMap<>();
    v.put("OPENING_ID", Long.toString(openingId));
    v.put("DISTRICT", recipients.district(orgUnitNo).name());
    v.put("DISTURBANCE_DESCRIPTION", app.disDistDesc());
    v.put("LICENSEE", keys.licenseeOpeningId());
    v.put("LICENSE", keys.forestFileId());
    v.put("CUTTING-PERMIT", keys.cuttingPermitId());
    v.put("BLOCK", keys.cutBlockId());
    v.put("LINK", link(openingId));
    return v;
  }
}
