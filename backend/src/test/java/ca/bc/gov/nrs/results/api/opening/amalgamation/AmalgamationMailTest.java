package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** licenseeAmalgDecisionEmail through MailNotifier.toUser. */
class AmalgamationMailTest {

  private static final AmalgamationMail.Decision D = new AmalgamationMail.Decision("900", "IDIR\\SUB", "2024-01-02",
      "Rejected", "Updated", "1, 2", null, null, null, "Rejection Note: \nx");

  private final MailNotifier notifier = mock(MailNotifier.class);
  private final AuditService audit = mock(AuditService.class);
  private final AmalgamationMail mail = new AmalgamationMail(notifier, audit);

  @Test
  void valuesAreTheLegacyPlaceholdersWithBlanksForNulls() {
    Map<String, String> v = AmalgamationMail.values(D);
    assertThat(v).containsEntry("OPENING_ID", "900").containsEntry("OPENING_ID_LIST", "1, 2")
        .containsEntry("LICENSE", "").containsEntry("CUTTING-PERMIT", "").containsEntry("BLOCK", "")
        .containsEntry("APPROVED_REJECTED", "Rejected").containsEntry("REJECT_NOTE", "Rejection Note: \nx");
  }

  @Test
  void approvalWritesTheOutcomeOnTheGivenEventAndReturnsTheWarnings() {
    when(notifier.toUser(eq("IDIR\\SUB"), eq("licenseeAmalgDecisionEmail"), anyMap(), eq(700L)))
        .thenReturn(List.of(UiMessage.info("NOTE: not found")));
    List<RuleViolation> r = mail.sendApproval(D, 700L);
    assertThat(r).extracting(RuleViolation::key).containsExactly("NOTE: not found");
  }

  @SuppressWarnings("unchecked")
  @Test
  void rejectionFlagsEachListedOpeningsEventOnlyWhenSent() {
    ArgumentCaptor<Consumer<Boolean>> after = ArgumentCaptor.forClass(Consumer.class);
    when(notifier.toUser(eq("IDIR\\SUB"), any(), anyMap(), isNull(), after.capture())).thenReturn(List.of());
    mail.sendRejection(D, java.util.Arrays.asList(11L, null, 12L));
    after.getValue().accept(false);
    verify(audit, never()).setEmailSentInd(org.mockito.ArgumentMatchers.anyLong(), any(), any());
    after.getValue().accept(true);
    verify(audit).setEmailSentInd(11L, "Y", "IDIR\\SUB");
    verify(audit).setEmailSentInd(12L, "Y", "IDIR\\SUB");
  }
}
