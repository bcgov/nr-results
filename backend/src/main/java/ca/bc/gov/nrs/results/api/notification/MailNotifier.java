package ca.bc.gov.nrs.results.api.notification;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Legacy {@code biz/EmailNotification} on top of {@link ResultsMailer}: the recipient rules and the
 * screen warnings of {@code sendEmailToDistrict}, {@code sendEmailToHQ}, {@code sendEmailToFPR} and
 * {@code sendEmailToUser}. Spec: docs/legacy/screens.md "E-mail notifications",
 * docs/legacy/business-rules-java.md "I1. Email"; usage in docs/notifications.md.
 *
 * <p>Each method resolves the recipient now (inside the caller's transaction) and returns the legacy
 * confirmation warnings for a missing address, which the caller adds to its screen messages; the
 * message itself is queued to send after the commit. A send failure is only logged (legacy's
 * {@code results.web.error.emailError} warning cannot be shown after the response is built).
 */
@Service
public class MailNotifier {

  private static final Logger log = LoggerFactory.getLogger(MailNotifier.class);

  /** Legacy {@code DateUtils.getSystemDate()} ({@code Constants.JAVA_DATE_FORMAT}). */
  public static final DateTimeFormatter LEGACY_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  static final String NO_DISTRICT_EMAIL = "results.web.error.noDistrictEmail";
  static final String USER_EMAIL_NOT_FOUND = "results.web.submittedBy.email.notfound";
  static final String TEMPLATE_NOT_FOUND = "results.web.error.templateNotFound";

  /** RESULTS_AUDIT_EVENT.USER_ID is VARCHAR2(30). */
  static final int AUDIT_USER_ID_MAX = 30;

  private final MailSmtpResultsMailer mailer;
  private final MailTemplates templates;
  private final MailRecipients recipients;
  private final MailOpenings openings;
  private final MailUserDirectory users;
  private final AuditService audit;
  private final TransactionTemplate newTransaction;
  private final MessageSource messages;
  private final String appUrl;
  private final Clock clock;

  @Autowired
  public MailNotifier(MailSmtpResultsMailer mailer, MailTemplates templates, MailRecipients recipients,
      MailOpenings openings, MailUserDirectory users, AuditService audit, PlatformTransactionManager txManager,
      MessageSource messages, @Value("${results.mail.app-url:}") String appUrl) {
    this(mailer, templates, recipients, openings, users, audit, requiresNew(txManager), messages, appUrl,
        Clock.systemDefaultZone());
  }

  MailNotifier(MailSmtpResultsMailer mailer, MailTemplates templates, MailRecipients recipients,
      MailOpenings openings, MailUserDirectory users, AuditService audit, TransactionTemplate newTransaction,
      MessageSource messages, String appUrl, Clock clock) {
    this.mailer = mailer;
    this.templates = templates;
    this.recipients = recipients;
    this.openings = openings;
    this.users = users;
    this.audit = audit;
    this.newTransaction = newTransaction;
    this.messages = messages;
    this.appUrl = appUrl == null ? "" : appUrl.trim().replaceAll("/+$", "");
    this.clock = clock;
  }

  private static TransactionTemplate requiresNew(PlatformTransactionManager txManager) {
    TransactionTemplate t = new TransactionTemplate(txManager);
    t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return t;
  }

  // ---------------------------------------------------------------- recipients

  /** {@code sendEmailToDistrict(orgUnitNo, ...)}: the district's inbox address. */
  public List<UiMessage> toDistrict(Long orgUnitNo, String template, Map<String, String> values) {
    return toInbox(() -> recipients.district(orgUnitNo), template, values);
  }

  /** {@code sendEmailToHQ}: org unit 1617's inbox address. */
  public List<UiMessage> toHq(String template, Map<String, String> values) {
    return toInbox(recipients::hq, template, values);
  }

  /** {@code sendEmailToFPR}: org unit 1610's inbox address. */
  public List<UiMessage> toFpr(String template, Map<String, String> values) {
    return toInbox(recipients::fpr, template, values);
  }

  /**
   * {@code sendEmailToUser(toUserId, ..., auditEventId)}: the user's address and display name from the
   * {@link MailUserDirectory}. When an audit event id is given, the outcome is written to it
   * ({@code RESULTS_SET_EMAIL_SENT_IND}: {@code EMAIL_SENT_IND} Y/N, {@code USER_ID} = the recipient's
   * display name, which RESULTS610 shows as "Sent To"). As legacy: an unknown user gives the warning with
   * the user id and leaves the audit row alone; a user without an address gives the warning with the
   * display name and marks the event 'N'.
   */
  public List<UiMessage> toUser(String userId, String template, Map<String, String> values, Long auditEventId) {
    return toUser(userId, template, values, auditEventId, null);
  }

  /**
   * As {@link #toUser(String, String, Map, Long)}, then {@code afterSend} with whether the e-mail went
   * out (legacy callers that branched on {@code sendEmailToUser}'s boolean, e.g. RESULTS210's per-opening
   * {@code EMAIL} update). It runs after the commit in its own transaction, after the audit update; it is
   * not called when the address is missing or the user is unknown (legacy: {@code false} right away).
   */
  public List<UiMessage> toUser(String userId, String template, Map<String, String> values, Long auditEventId,
      Consumer<Boolean> afterSend) {
    Optional<UiMessage> missing = templateMissing(template);
    if (missing.isPresent()) return List.of(missing.get());
    Optional<MailRecipient> found = users.find(userId);
    if (found.isEmpty()) {
      return List.of(UiMessage.info(text(USER_EMAIL_NOT_FOUND, userId)));
    }
    MailRecipient to = found.get();
    String sentTo = truncate(to.name());
    if (!to.hasEmail()) {
      if (auditEventId != null) audit.setEmailSentInd(auditEventId, "N", sentTo);
      return List.of(UiMessage.info(text(USER_EMAIL_NOT_FOUND, to.name())));
    }
    mailer.sendAfterCommit(message(template, to, values), sent -> {
      if (auditEventId == null && afterSend == null) return;
      newTransaction.executeWithoutResult(s -> {
        if (auditEventId != null) audit.setEmailSentInd(auditEventId, sent ? "Y" : "N", sentTo);
        if (afterSend != null) afterSend.accept(sent);
      });
    });
    return List.of();
  }

  // ---------------------------------------------------------------- values

  /** The opening's admin district and prime licence / CP / block, as the legacy tombstone gave them. */
  public MailOpenings.OpeningMailFacts openingFacts(long openingId) {
    return openings.facts(openingId);
  }

  /** Legacy {@code DateUtils.getSystemDate()}: today as {@code yyyy-MM-dd}. */
  public String today() {
    return LocalDate.now(clock).format(LEGACY_DATE);
  }

  /**
   * {@code ${LINK}} for an opening's event history. Legacy:
   * {@code <results-url>?isMenuPick=true&tabscreen=results610EventTrackHistAction.do&...&p_opening_id=<id>};
   * here the RESULTS610 route of this app under {@code results.mail.app-url} (RESULTS_APP_URL).
   */
  public String openingHistoryLink(Object openingId) {
    return appUrl + "/event-tracking/history?type=O&openingId=" + (openingId == null ? "" : openingId);
  }

  /** {@code ${LINK}} base: {@code results.mail.app-url}, for callers building other screen links. */
  public String appUrl() {
    return appUrl;
  }

  // ---------------------------------------------------------------- internals

  private List<UiMessage> toInbox(Supplier<MailRecipient> recipient, String template, Map<String, String> values) {
    Optional<UiMessage> missing = templateMissing(template);
    if (missing.isPresent()) return List.of(missing.get());
    MailRecipient to = recipient.get();
    if (!to.hasEmail()) {
      return List.of(UiMessage.info(text(NO_DISTRICT_EMAIL, to.name())));
    }
    mailer.sendAfterCommit(message(template, to, values));
    return List.of();
  }

  private Optional<UiMessage> templateMissing(String template) {
    if (templates.find(template).isPresent()) return Optional.empty();
    log.error("E-mail template {} not found", template);
    return Optional.of(UiMessage.error(text(TEMPLATE_NOT_FOUND, template)));
  }

  private static MailMessage message(String template, MailRecipient to, Map<String, String> values) {
    Map<String, String> v = new LinkedHashMap<>();
    if (values != null) values.forEach((k, val) -> v.put(MailTemplates.stripBraces(k), val == null ? "" : val));
    v.put("TO_EMAIL", to.email());
    v.put("TO_RECIPIENT", to.name());
    return new MailMessage(template, List.of(to.email()), List.of(), v);
  }

  private String text(String key, String arg) {
    return messages.getMessage(key, new Object[] {arg == null ? "" : arg}, key, Locale.CANADA);
  }

  static String truncate(String s) {
    if (s == null) return "";
    return s.length() <= AUDIT_USER_ID_MAX ? s : s.substring(0, AUDIT_USER_ID_MAX);
  }
}
