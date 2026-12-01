package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeDecisions.Decision;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Header;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** RESULTS_505_STDS_PROPOSAL.APPROVE / REJECT in Java: checks, audit, revision, pre-approval delete, e-mail. */
class StandardsRegimeDecisionsTest {

  StandardsRegimeDao dao = mock(StandardsRegimeDao.class);
  StandardsRegimeReader reader = mock(StandardsRegimeReader.class);
  AuditService audit = mock(AuditService.class);
  MailNotifier notifier = mock(MailNotifier.class);
  @SuppressWarnings("unchecked")
  ObjectProvider<MailNotifier> mail = mock(ObjectProvider.class);
  StandardsRegimeDecisions decisions;

  static final Caller APPROVER = StandardsRegimeButtonsTest.caller(StandardsRegimeButtonsTest.DISTRICT_10,
      ResultsRoles.APPROVAL);
  static final Caller OTHER_DISTRICT = StandardsRegimeButtonsTest.caller(StandardsRegimeButtonsTest.DISTRICT_99,
      ResultsRoles.APPROVAL);
  static final Map<String, Object> ROW = Map.of("STANDARDS_REGIME_ID", 5L);

  static Header header(String status) {
    return new Header(5L, "", "My regime", "obj", "", "", "", status, "Submitted", "2026-01-01", "2030-01-01", "Y",
        "", "", "", "", "", "", "old note", "IDIR\\SUBMITTER", "", "N", "IDIR\\X", 3L);
  }

  static StandardsRegimeReader.Facts facts(String status) {
    Header h = header(status);
    return new StandardsRegimeReader.Facts(h, StandardsRegimeButtonsTest.regime(status, false, ""));
  }

  @BeforeEach
  void setUp() {
    decisions = new StandardsRegimeDecisions(dao, reader, audit, new WebadeActions(), mail);
    when(mail.getIfAvailable()).thenReturn(notifier);
    when(notifier.toUser(anyString(), anyString(), any(), any())).thenReturn(List.of());
    when(reader.facts(5L)).thenReturn(facts("SUB"));
    when(reader.header(5L)).thenReturn(header("SUB"));
    when(dao.lockRow(5L)).thenReturn(ROW);
    when(dao.readRow(5L)).thenReturn(ROW);
    when(audit.startEvent(any())).thenReturn(new AuditContext(900L, null, 5L, null, null, "APP", "IDIR\\A"));
  }

  @Test
  void approveWritesAuditUpdateDeletesPreApprovalAndMailsTheSubmitter() {
    when(dao.approve(5L, "2026-02-01", "2031-01-01", 3L, "IDIR\\A")).thenReturn(1);

    ApprovalOutcome out = decisions.approve(5L, new Decision("2026-02-01", "2031-01-01", null, 3L), APPROVER);

    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("APP");
    assertThat(ev.getValue().description()).isEqualTo("Standard is approved.");
    assertThat(ev.getValue().userId()).isEqualTo("IDIR\\SUBMITTER");
    assertThat(ev.getValue().regimeStatus()).isEqualTo("APP");
    assertThat(ev.getValue().standardsRegimeId()).isEqualTo(5L);
    verify(audit).record("STANDARDS_REGIME", "U", ROW, ROW);
    verify(dao).deletePreApprovals(5L);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> values = ArgumentCaptor.forClass(Map.class);
    verify(notifier).toUser(eq("IDIR\\SUBMITTER"), eq("standardsProposalEmail"), values.capture(), eq(900L));
    assertThat(values.getValue()).containsEntry("STANDARDS_ID", "5").containsEntry("STANDARDS_NAME", "My regime")
        .containsEntry("APPROVED_REJECTED", "approved").containsEntry("DISTRICT_MANAGER", "IDIR\\A")
        .containsEntry("REJECT_NOTE", "");
    assertThat(out.messages()).extracting(RuleViolation::key).containsExactly("results.web.warning.save.success");
  }

  @Test
  void staleRevisionIsRecordModifiedAndNothingElseHappens() {
    when(dao.approve(anyLong(), any(), any(), anyLong(), any())).thenReturn(0);
    assertThatThrownBy(() -> decisions.approve(5L, new Decision("", "", null, 2L), APPROVER))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_505_STDS_PROPOSAL", "APPROVE", "STANDARDS_REGIME"));
    verify(dao, never()).deletePreApprovals(anyLong());
    verify(notifier, never()).toUser(any(), any(), any(), any());
  }

  @Test
  void approverOutsideTheRegimesOrgUnitsIsRefused() {
    assertThatThrownBy(() -> decisions.approve(5L, new Decision("", "", null, 3L), OTHER_DISTRICT))
        .isInstanceOf(BusinessRuleException.class).hasMessage(StandardsRegimeDecisions.APPROVE_REFUSED);
    verify(audit, never()).startEvent(any());
  }

  @Test
  void deletedRegimeIsRecordModified() {
    when(dao.lockRow(5L)).thenReturn(null);
    assertThatThrownBy(() -> decisions.approve(5L, new Decision("", "", null, 3L), APPROVER))
        .isInstanceOf(BusinessRuleException.class).hasMessage("results.web.usr.database.record.modified");
  }

  @Test
  void inboxApprovalSkipsARegimeNoLongerSubmitted() {
    when(reader.header(5L)).thenReturn(header("APP"));
    assertThat(decisions.approve(5L, StandardsRegimeButtonsTest.DISTRICT_10).messages()).isEmpty();
    verify(dao, never()).approve(anyLong(), any(), any(), anyLong(), any());
  }

  @Test
  void rejectNeedsANote() {
    assertThatThrownBy(() -> decisions.reject(5L, new Decision("", "", "", 3L), APPROVER))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> {
          RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
          assertThat(v.key()).isEqualTo("sil.error.usr.required");
          assertThat(v.args()).containsExactly("Rejection Note");
        });
  }

  @Test
  void rejectSetsDraftWithTheNoteAndMailsRejected() {
    when(dao.reject(5L, "2026-01-01", "", "Fix layer 4", 3L, "IDIR\\A")).thenReturn(1);
    when(notifier.toUser(anyString(), anyString(), any(), any()))
        .thenReturn(List.of(UiMessage.info("NOTE: Email address was not found for userid: IDIR\\SUBMITTER")));

    ApprovalOutcome out = decisions.reject(5L, new Decision("2026-01-01", "", "Fix layer 4", 3L), APPROVER);

    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("REJ");
    assertThat(ev.getValue().description())
        .isEqualTo("Standard proposed is rejected. Rejection note contents: Fix layer 4");
    assertThat(ev.getValue().regimeStatus()).isNull(); // looked up (SUB), as legacy
    verify(dao).deletePreApprovals(5L);
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> values = ArgumentCaptor.forClass(Map.class);
    verify(notifier).toUser(eq("IDIR\\SUBMITTER"), eq("standardsProposalEmail"), values.capture(), eq(900L));
    assertThat(values.getValue()).containsEntry("APPROVED_REJECTED", "rejected")
        .containsEntry("REJECT_NOTE", "Fix layer 4");
    assertThat(out.messages()).extracting(RuleViolation::key)
        .containsExactly("results.web.warning.save.success", StandardsRegimeDecisions.MAIL_NOTICE);
  }

  @Test
  void rejectRefusedForADraft() {
    when(reader.facts(5L)).thenReturn(facts("DFT"));
    assertThatThrownBy(() -> decisions.reject(5L, new Decision("", "", "x", 3L), APPROVER))
        .isInstanceOf(BusinessRuleException.class).hasMessage(StandardsRegimeDecisions.REJECT_REFUSED);
  }

  @Test
  void approvalWithoutAMailServiceStillSucceeds() {
    when(mail.getIfAvailable()).thenReturn(null);
    when(dao.approve(anyLong(), any(), any(), anyLong(), any())).thenReturn(1);
    assertThat(decisions.approve(5L, new Decision("", "", null, 3L), APPROVER).messages()).hasSize(1);
  }

  @Test
  void datesAreValidatedWithTheLegacyMessages() {
    assertThatThrownBy(() -> StandardsRegimeDates.validate("2026-13-01", ""))
        .isInstanceOf(BusinessRuleException.class);
    assertThatThrownBy(() -> StandardsRegimeDates.validate("2026/01/01", ""))
        .isInstanceOf(BusinessRuleException.class).hasMessage("sil.error.usr.date.format.general");
    assertThatThrownBy(() -> StandardsRegimeDates.validate("2027-01-01", "2026-01-01"))
        .isInstanceOf(BusinessRuleException.class).hasMessage("sil.error.usr.field.lessthanequal");
    StandardsRegimeDates.validate("2026-01-01", "2026-01-01");
    StandardsRegimeDates.validate("", "");
  }
}
