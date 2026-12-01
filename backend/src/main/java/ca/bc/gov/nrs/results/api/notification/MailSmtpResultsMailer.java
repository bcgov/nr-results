package ca.bc.gov.nrs.results.api.notification;

import ca.bc.gov.nrs.results.api.notification.MailTemplates.MailTemplate;
import ca.bc.gov.nrs.results.api.notification.MailTemplates.RenderedMail;
import jakarta.mail.Message;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * {@link ResultsMailer} over the BC Gov SMTP relay (migration plan Q11), reproducing legacy
 * {@code biz/EmailNotification.sendEmail} + {@code utils/EmailDelivery}:
 * <ul>
 *   <li>from {@code results.mail.from} (legacy {@code email-from-address}), header {@code X-Mailer} = the
 *   from address, sent date set, no SMTP authentication;</li>
 *   <li>the body as the single text/plain part of a {@code multipart/mixed} message;</li>
 *   <li>CC entries that are blank are dropped (legacy {@code createMessage});</li>
 *   <li>{@code ${TO_EMAIL}} = the To address(es) and {@code ${TO_RECIPIENT}} = the recipient's name
 *   (pass it in the values; defaults to the To address).</li>
 * </ul>
 * Sending happens after the surrounding transaction commits (nothing on rollback); a failure is logged
 * and never thrown, as legacy only showed a warning. With {@code results.mail.send-enabled=false} the
 * rendered message is logged instead of sent.
 */
@Service
public class MailSmtpResultsMailer implements ResultsMailer {

  private static final Logger log = LoggerFactory.getLogger(MailSmtpResultsMailer.class);

  private final ObjectProvider<JavaMailSender> sender;
  private final MailTemplates templates;
  private final String from;
  private final boolean enabled;

  public MailSmtpResultsMailer(ObjectProvider<JavaMailSender> sender, MailTemplates templates,
      @Value("${results.mail.from:}") String from,
      @Value("${results.mail.send-enabled:true}") boolean enabled) {
    this.sender = sender;
    this.templates = templates;
    this.from = from == null ? "" : from.trim();
    this.enabled = enabled;
  }

  @Override
  public void sendAfterCommit(MailMessage message) {
    sendAfterCommit(message, null);
  }

  /**
   * As {@link #sendAfterCommit(MailMessage)}, then tells {@code outcome} whether the message was handed
   * to the SMTP relay (legacy {@code emailSent} Y/N, used for {@code RESULTS_AUDIT_EVENT.EMAIL_SENT_IND}).
   * The callback runs after the commit, outside the business transaction.
   */
  public void sendAfterCommit(MailMessage message, Consumer<Boolean> outcome) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          deliverAndReport(message, outcome);
        }
      });
    } else {
      deliverAndReport(message, outcome);
    }
  }

  private void deliverAndReport(MailMessage message, Consumer<Boolean> outcome) {
    boolean sent = deliver(message);
    if (outcome != null) {
      try {
        outcome.accept(sent);
      } catch (RuntimeException e) {
        log.error("E-mail outcome handler failed for template {}", message.template(), e);
      }
    }
  }

  /** Renders and sends now. Never throws; true when the relay accepted the message. */
  boolean deliver(MailMessage message) {
    try {
      Optional<MailTemplate> template = templates.find(message.template());
      if (template.isEmpty()) {
        // legacy: results.web.error.templateNotFound
        log.error("E-mail template {} is either empty or does not exist; e-mail not sent", message.template());
        return false;
      }
      List<String> to = nonBlank(message.to());
      List<String> cc = nonBlank(message.cc());
      String toText = String.join(", ", to);
      Map<String, String> values = new HashMap<>();
      values.put("TO_EMAIL", toText);
      values.put("TO_RECIPIENT", toText);
      message.values().forEach((k, v) -> values.put(MailTemplates.stripBraces(k), v));
      RenderedMail mail = templates.render(template.get(), values);

      if (to.isEmpty()) {
        log.warn("E-mail {} not sent: no recipient address", message.template());
        return false;
      }
      if (!enabled) {
        log.info("E-mail sending disabled (results.mail.send-enabled=false); not sent:\nFrom: {}\nTo: {}\nCc: {}"
            + "\nSubject: {}\n{}", from, toText, String.join(", ", cc), mail.subject(), mail.body());
        return false;
      }
      if (from.isEmpty()) {
        log.error("E-mail {} to {} not sent: results.mail.from (RESULTS_MAIL_FROM) is not set",
            message.template(), toText);
        return false;
      }
      JavaMailSender mailSender = sender.getIfAvailable();
      if (mailSender == null) {
        log.error("E-mail {} to {} not sent: no JavaMailSender (spring.mail.host)", message.template(), toText);
        return false;
      }
      mailSender.send(mime(mailSender, to, cc, mail));
      log.info("E-mail {} sent to {}", message.template(), toText);
      return true;
    } catch (Exception e) {
      // legacy: results.web.error.emailError (a warning; the business change stays committed)
      log.error("There was a problem sending e-mail {} to {}", message.template(), message.to(), e);
      return false;
    }
  }

  private MimeMessage mime(JavaMailSender mailSender, List<String> to, List<String> cc, RenderedMail mail)
      throws Exception {
    MimeMessage msg = mailSender.createMimeMessage();
    msg.setFrom(new InternetAddress(from));
    msg.setRecipients(Message.RecipientType.TO, addresses(to));
    if (!cc.isEmpty()) {
      msg.setRecipients(Message.RecipientType.CC, addresses(cc));
    }
    msg.setSubject(mail.subject(), StandardCharsets.UTF_8.name());
    msg.setHeader("X-Mailer", from);
    msg.setSentDate(new Date());
    MimeBodyPart text = new MimeBodyPart();
    text.setText(mail.body(), StandardCharsets.UTF_8.name());
    MimeMultipart multipart = new MimeMultipart();
    multipart.addBodyPart(text);
    msg.setContent(multipart);
    return msg;
  }

  private static InternetAddress[] addresses(List<String> list) throws Exception {
    InternetAddress[] out = new InternetAddress[list.size()];
    for (int i = 0; i < list.size(); i++) out[i] = new InternetAddress(list.get(i));
    return out;
  }

  private static List<String> nonBlank(List<String> in) {
    List<String> out = new ArrayList<>();
    for (String s : in) {
      if (s != null && !s.isBlank()) out.add(s.trim());
    }
    return out;
  }
}
