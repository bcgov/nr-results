package ca.bc.gov.nrs.results.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class MailNotifierTest {

  private MailSmtpResultsMailer mailer;
  private MailRecipients recipients;
  private MailUserDirectory users;
  private AuditService audit;
  private PlatformTransactionManager tx;
  private MailNotifier notifier;

  @BeforeEach
  void setUp() {
    mailer = mock(MailSmtpResultsMailer.class);
    recipients = mock(MailRecipients.class);
    users = mock(MailUserDirectory.class);
    audit = mock(AuditService.class);
    tx = mock(PlatformTransactionManager.class);
    StaticMessageSource messages = new StaticMessageSource();
    messages.addMessage(MailNotifier.NO_DISTRICT_EMAIL, java.util.Locale.CANADA,
        "The district {0} does not have an email address defined.  Unable to send email to district.");
    messages.addMessage(MailNotifier.USER_EMAIL_NOT_FOUND, java.util.Locale.CANADA,
        "NOTE: Email address was not found for userid: {0}, email was not sent.");
    messages.addMessage(MailNotifier.TEMPLATE_NOT_FOUND, java.util.Locale.CANADA,
        "The email template {0} is either empty or does not exist.  Please contact the system administrator.");
    notifier = new MailNotifier(mailer, new MailTemplates(), recipients, mock(MailOpenings.class), users, audit,
        new TransactionTemplate(tx), messages, "https://results.example/",
        Clock.fixed(Instant.parse("2026-11-30T20:00:00Z"), ZoneId.of("America/Vancouver")));
  }

  @Test
  void districtWithAnAddressIsQueuedWithTheLegacyRecipientName() {
    when(recipients.district(1817L)).thenReturn(new MailRecipient("dmk@gov.bc.ca", "DMK - Mackenzie"));
    List<UiMessage> out = notifier.toDistrict(1817L, "districtAmendSubmitEmail", Map.of("OPENING_ID", "42"));
    assertThat(out).isEmpty();
    ArgumentCaptor<MailMessage> m = ArgumentCaptor.forClass(MailMessage.class);
    verify(mailer).sendAfterCommit(m.capture());
    assertThat(m.getValue().to()).containsExactly("dmk@gov.bc.ca");
    assertThat(m.getValue().values()).containsEntry("TO_RECIPIENT", "DMK - Mackenzie")
        .containsEntry("TO_EMAIL", "dmk@gov.bc.ca").containsEntry("OPENING_ID", "42");
  }

  @Test
  void districtWithoutAnAddressIsTheNoDistrictEmailConfirmation() {
    when(recipients.hq()).thenReturn(new MailRecipient("", "HFPSP - Silviculture Practices Section"));
    List<UiMessage> out = notifier.toHq("hqOpeningRemovalEmail", Map.of());
    assertThat(out).containsExactly(UiMessage.info("The district HFPSP - Silviculture Practices Section does not"
        + " have an email address defined.  Unable to send email to district."));
    verify(mailer, never()).sendAfterCommit(any());
  }

  @Test
  void fprUsesItsOwnInbox() {
    when(recipients.fpr()).thenReturn(new MailRecipient("hfp@gov.bc.ca", "HFP - Forest Practices Branch"));
    assertThat(notifier.toFpr("fprFrpaDecisionEmail", Map.of())).isEmpty();
    verify(mailer).sendAfterCommit(any());
  }

  @Test
  void aMissingTemplateIsTheTemplateNotFoundError() {
    List<UiMessage> out = notifier.toDistrict(1L, "nope", Map.of());
    assertThat(out).containsExactly(UiMessage.error(
        "The email template nope is either empty or does not exist.  Please contact the system administrator."));
    verifyNoInteractions(recipients, mailer);
  }

  @Test
  void unknownUserIsTheNotFoundConfirmationWithTheUserIdAndNoAuditUpdate() {
    when(users.find("IDIR\\OTHER")).thenReturn(Optional.empty());
    List<UiMessage> out = notifier.toUser("IDIR\\OTHER", "licenseeAmendSubmitEmail", Map.of(), 9L);
    assertThat(out).containsExactly(
        UiMessage.info("NOTE: Email address was not found for userid: IDIR\\OTHER, email was not sent."));
    verifyNoInteractions(audit, mailer);
  }

  @Test
  void userWithoutAnAddressIsTheNotFoundConfirmationWithTheNameAndMarksTheEventN() {
    when(users.find("IDIR\\JS")).thenReturn(Optional.of(new MailRecipient("", "Smith, Jane")));
    List<UiMessage> out = notifier.toUser("IDIR\\JS", "licenseeAmendSubmitEmail", Map.of(), 9L);
    assertThat(out).containsExactly(
        UiMessage.info("NOTE: Email address was not found for userid: Smith, Jane, email was not sent."));
    verify(audit).setEmailSentInd(9L, "N", "Smith, Jane");
    verifyNoInteractions(mailer);
  }

  @Test
  @SuppressWarnings("unchecked")
  void userEmailOutcomeIsWrittenToTheAuditEventInANewTransaction() {
    String longName = "Smithsonian-Featherstonehaugh, Jane IIT:EX";
    when(users.find("IDIR\\JS")).thenReturn(Optional.of(new MailRecipient("jane@gov.bc.ca", longName)));
    assertThat(notifier.toUser("IDIR\\JS", "licenseeOpeningRemovalEmail", Map.of(), 9L)).isEmpty();
    ArgumentCaptor<Consumer<Boolean>> cb = ArgumentCaptor.forClass(Consumer.class);
    verify(mailer).sendAfterCommit(any(MailMessage.class), cb.capture());
    verify(audit, never()).setEmailSentInd(anyLong(), anyString(), anyString());

    cb.getValue().accept(true);
    verify(audit).setEmailSentInd(9L, "Y", longName.substring(0, 30));
    verify(tx).getTransaction(any());
    cb.getValue().accept(false);
    verify(audit).setEmailSentInd(eq(9L), eq("N"), anyString());
  }

  @Test
  @SuppressWarnings("unchecked")
  void withoutAnAuditEventNothingIsUpdated() {
    when(users.find("IDIR\\JS")).thenReturn(Optional.of(new MailRecipient("jane@gov.bc.ca", "Jane")));
    notifier.toUser("IDIR\\JS", "licenseeOpeningRemovalEmail", Map.of(), null);
    ArgumentCaptor<Consumer<Boolean>> cb = ArgumentCaptor.forClass(Consumer.class);
    verify(mailer).sendAfterCommit(any(MailMessage.class), cb.capture());
    cb.getValue().accept(true);
    verifyNoInteractions(audit);
  }

  @Test
  void legacyValues() {
    assertThat(notifier.today()).isEqualTo("2026-11-30");
    assertThat(notifier.openingHistoryLink(42L))
        .isEqualTo("https://results.example/event-tracking/history?type=O&openingId=42");
  }

  @Test
  @SuppressWarnings("unchecked")
  void afterSendRunsWithTheOutcome() {
    when(users.find("IDIR\\JS")).thenReturn(Optional.of(new MailRecipient("jane@gov.bc.ca", "Jane")));
    List<Boolean> seen = new java.util.ArrayList<>();
    notifier.toUser("IDIR\\JS", "licenseeAmalgDecisionEmail", Map.of(), null, seen::add);
    ArgumentCaptor<Consumer<Boolean>> cb = ArgumentCaptor.forClass(Consumer.class);
    verify(mailer).sendAfterCommit(any(MailMessage.class), cb.capture());
    cb.getValue().accept(false);
    assertThat(seen).containsExactly(false);
    verifyNoInteractions(audit);
  }
}
