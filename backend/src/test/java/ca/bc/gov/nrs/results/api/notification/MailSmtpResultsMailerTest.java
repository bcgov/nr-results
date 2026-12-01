package ca.bc.gov.nrs.results.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class MailSmtpResultsMailerTest {

  private JavaMailSender sender;
  private ObjectProvider<JavaMailSender> provider;
  private final List<Boolean> outcomes = new ArrayList<>();

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    sender = mock(JavaMailSender.class);
    when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
    provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(sender);
  }

  @AfterEach
  void tearDown() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  private MailSmtpResultsMailer mailer(String from, boolean enabled) {
    return new MailSmtpResultsMailer(provider, new MailTemplates(), from, enabled);
  }

  private static MailMessage retire(List<String> cc) {
    return new MailMessage("hqOpeningRemovalEmail", List.of("hq@gov.bc.ca"), cc,
        Map.of("TO_RECIPIENT", "HFPSP - Silviculture", "OPENING_ID", "42", "DATE", "2026-11-30", "LICENSE", "A1",
            "CUTTING-PERMIT", "", "BLOCK", "7"));
  }

  @Test
  void withoutATransactionItSendsAtOnceLikeLegacy() throws Exception {
    mailer("results@gov.bc.ca", true).sendAfterCommit(retire(Arrays.asList("", " ", "cc@gov.bc.ca")), outcomes::add);

    ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    verify(sender).send(sent.capture());
    MimeMessage m = sent.getValue();
    assertThat(m.getFrom()[0].toString()).isEqualTo("results@gov.bc.ca");
    assertThat(m.getRecipients(Message.RecipientType.TO)[0].toString()).isEqualTo("hq@gov.bc.ca");
    assertThat(m.getRecipients(Message.RecipientType.CC)).extracting(Object::toString).containsExactly("cc@gov.bc.ca");
    assertThat(m.getSubject()).isEqualTo("Opening Retired");
    assertThat(m.getHeader("X-Mailer")[0]).isEqualTo("results@gov.bc.ca");
    assertThat(m.getSentDate()).isNotNull();
    MimeMultipart mp = (MimeMultipart) m.getContent();
    assertThat(mp.getCount()).isEqualTo(1);
    String body = (String) mp.getBodyPart(0).getContent();
    assertThat(body).contains("This message was sent to: HFPSP - Silviculture \n")
        .contains("the opening 42\nhas been retired as of 2026-11-30.").contains("CP: \nBLOCK: 7");
    assertThat(outcomes).containsExactly(true);
  }

  @Test
  void insideATransactionItWaitsForTheCommit() {
    TransactionSynchronizationManager.initSynchronization();
    mailer("results@gov.bc.ca", true).sendAfterCommit(retire(List.of()), outcomes::add);
    verify(sender, never()).send(any(MimeMessage.class));

    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) s.afterCommit();
    verify(sender).send(any(MimeMessage.class));
    assertThat(outcomes).containsExactly(true);
  }

  @Test
  void nothingIsSentOnRollback() {
    TransactionSynchronizationManager.initSynchronization();
    mailer("results@gov.bc.ca", true).sendAfterCommit(retire(List.of()));
    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
      s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
    }
    verify(sender, never()).send(any(MimeMessage.class));
  }

  @Test
  void aSendFailureIsLoggedNotThrown() {
    doThrow(new MailSendException("relay down")).when(sender).send(any(MimeMessage.class));
    mailer("results@gov.bc.ca", true).sendAfterCommit(retire(List.of()), outcomes::add);
    assertThat(outcomes).containsExactly(false);
  }

  @Test
  void theKillSwitchLogsInsteadOfSending() {
    mailer("results@gov.bc.ca", false).sendAfterCommit(retire(List.of()), outcomes::add);
    verify(sender, never()).send(any(MimeMessage.class));
    verify(sender, never()).createMimeMessage();
    assertThat(outcomes).containsExactly(false);
  }

  @Test
  void noFromAddressNoRecipientOrNoTemplateIsNotSent() {
    mailer("", true).sendAfterCommit(retire(List.of()), outcomes::add);
    mailer("results@gov.bc.ca", true).sendAfterCommit(
        new MailMessage("hqOpeningRemovalEmail", List.of(" "), null, null), outcomes::add);
    mailer("results@gov.bc.ca", true).sendAfterCommit(
        new MailMessage("noSuchTemplate", List.of("a@b.c"), null, null), outcomes::add);
    verify(sender, never()).send(any(MimeMessage.class));
    assertThat(outcomes).containsExactly(false, false, false);
  }

  @Test
  void aThrowingOutcomeHandlerDoesNotEscape() {
    mailer("results@gov.bc.ca", true).sendAfterCommit(retire(List.of()), b -> {
      throw new IllegalStateException("boom");
    });
    verify(sender).send(any(MimeMessage.class));
  }
}
