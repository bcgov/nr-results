package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationView.OpeningRow;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** RESULTS210 button rules, status guard, approve / reject / pre-approve flows. */
class Amg210ServiceTest {

  private static final long OA = 55L;
  private static final long NEW = 900L;
  private static final UserContext USER = new UserContext("IDIR\\U", "RESULTS_APPROVAL", true, 1817L, "D", "", "");

  private AmalgamationDao dao;
  private AmalgamationEngine engine;
  private AmalgamationMail mail;
  private Amg210Access access;
  private InboxPreApproval preApproval;
  private MilestoneRecalc milestones;
  private AuditService audit;
  private Map<String, Object> header;

  @BeforeEach
  void setUp() {
    dao = mock(AmalgamationDao.class);
    engine = mock(AmalgamationEngine.class);
    mail = mock(AmalgamationMail.class);
    access = mock(Amg210Access.class);
    preApproval = mock(InboxPreApproval.class);
    milestones = mock(MilestoneRecalc.class);
    audit = mock(AuditService.class);
    header = new HashMap<>(Map.of("NEW_OPENING_ID", NEW, "SUBMITTED_BY", "IDIR\\SUB", "SUBMISSION_DATE",
        "2024-01-02", "XML_SUBMISSION_IND", "N", "ORG_UNIT_NO", 1817L, "OPENING_STATUS_CODE", "AMG"));
    when(dao.header(OA)).thenReturn(header);
    when(dao.children(OA)).thenReturn(List.of(row(1, "Y"), row(2, "N")));
    when(dao.primeTenure(NEW)).thenReturn(Map.of("FOREST_FILE_ID", "A1"));
    when(dao.latestAuditEvent(NEW)).thenReturn(700L);
    when(preApproval.find(any())).thenReturn(Optional.empty());
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  private static OpeningRow row(long id, String primary) {
    return new OpeningRow(id, "1", null, null, null, null, primary);
  }

  @SuppressWarnings("unchecked")
  private Amg210Service service(boolean deleteChildren) {
    ObjectProvider<InboxPreApproval> p = mock(ObjectProvider.class);
    when(p.getIfAvailable()).thenReturn(preApproval);
    when(p.getObject()).thenReturn(preApproval);
    return new Amg210Service(dao, engine, mail, access, p, milestones, audit,
        new StoredObjects(mock(ObjectStore.class)), deleteChildren);
  }

  private void approver() {
    when(access.can(Amg210Access.APPROVE)).thenReturn(true);
    when(access.can(Amg210Access.NOT_APPROVE)).thenReturn(true);
  }

  private void previewer() {
    when(access.preview()).thenReturn(true);
    when(access.can(Amg210Access.NOT_APPROVE)).thenReturn(true);
  }

  // ── buttons ───────────────────────────────────────────────────────────

  @Test
  void approverSeesApproveNotPreApprove() {
    approver();
    AmalgamationView v = service(false).view(OA, USER);
    assertThat(v.buttons().approveEnabled()).isTrue();
    assertThat(v.buttons().notApproveEnabled()).isTrue();
    assertThat(v.buttons().preApproveVisible()).isFalse();
    assertThat(v.newOpeningId()).isEqualTo(NEW);
    assertThat(v.amalgamatedOpenings()).hasSize(2);
  }

  @Test
  void previewerOfTheDistrictSeesPreApproveUntilPreApproved() {
    previewer();
    assertThat(service(false).view(OA, USER).buttons().preApproveVisible()).isTrue();
    UserContext other = new UserContext("IDIR\\P", "RESULTS_PREVIEW", true, 1111L, "D", "", "");
    assertThat(service(false).view(OA, other).buttons().preApproveVisible()).isFalse();
    when(preApproval.find(PreviewKey.amalgamation(OA))).thenReturn(Optional.of(
        new InboxPreApproval.Preview(3L, "IDIR\\P", LocalDateTime.of(2024, 3, 4, 5, 6), "ok", 1L)));
    AmalgamationView v = service(false).view(OA, USER);
    assertThat(v.buttons().preApproveVisible()).isFalse();
    assertThat(v.preApproval().datePreviewed()).isEqualTo("2024-03-04");
    assertThat(v.preApproval().previewerComment()).isEqualTo("ok");
  }

  @Test
  void systemAdminMayApproveAndNotApprove() {
    when(access.systemAdmin()).thenReturn(true);
    AmalgamationView v = service(false).view(OA, USER);
    assertThat(v.buttons().approveEnabled()).isTrue();
    assertThat(v.buttons().notApproveEnabled()).isTrue();
  }

  @Test
  void aVanishedRequestIsRecordModified2() {
    when(dao.header(OA)).thenReturn(null);
    assertThatThrownBy(() -> service(false).view(OA, USER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.web.usr.database.record.modified2"));
  }

  // ── approve ───────────────────────────────────────────────────────────

  @Test
  void approveOnlineMergesThenMilestonesThenMailsWithTheLegacyMessages() {
    approver();
    when(engine.merge(NEW, USER)).thenReturn(List.of());
    when(mail.sendApproval(any(), any())).thenReturn(List.of());
    ApprovalOutcome out = service(false).approve(OA, USER);
    InOrder o = inOrder(engine, milestones, audit, mail);
    o.verify(engine).merge(NEW, USER);
    o.verify(milestones).updateOpeningMilestones(NEW, USER);
    o.verify(audit).stop();
    ArgumentCaptor<AmalgamationMail.Decision> d = ArgumentCaptor.forClass(AmalgamationMail.Decision.class);
    o.verify(mail).sendApproval(d.capture(), eq(700L));
    assertThat(d.getValue().approvedOrRejected()).isEqualTo("Approved");
    assertThat(d.getValue().openingIdList()).isEqualTo("1, 2");
    assertThat(d.getValue().note()).isEqualTo("The new opening id is 900");
    assertThat(d.getValue().licence()).isEqualTo("A1");
    assertThat(d.getValue().submittedBy()).isEqualTo("IDIR\\SUB");
    assertThat(out.messages()).extracting(RuleViolation::key).containsExactly(
        "results.web.warning.amalgamation.approval.success", "results.web.warning.save.success");
    verify(engine, never()).approveXmlSubmission(anyLong(), any(), eq(false));
  }

  @Test
  void approveEsfUsesTheXmlPathWithTheR3Switch() {
    approver();
    header.put("XML_SUBMISSION_IND", "Y");
    when(engine.approveXmlSubmission(anyLong(), any(), eq(true))).thenReturn(List.of());
    service(true).approve(OA, USER);
    verify(engine).approveXmlSubmission(NEW, USER, true);
    verify(engine, never()).merge(anyLong(), any());
  }

  @Test
  void approveIsRefusedWithoutTheRoleOrWhenNoLongerPending() {
    assertThatThrownBy(() -> service(false).approve(OA, USER)).isInstanceOf(AccessDeniedException.class);
    when(access.can(Amg210Access.INBOX_APPROVE)).thenReturn(true);
    header.put("OPENING_STATUS_CODE", "APP");
    assertThatThrownBy(() -> service(false).approve(OA, USER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.web.usr.database.opening.status.changed"));
    verify(engine, never()).merge(anyLong(), any());
  }

  @Test
  void mailWarningsComeBeforeTheSuccessMessages() {
    approver();
    when(engine.merge(NEW, USER)).thenReturn(List.of());
    when(mail.sendApproval(any(), any())).thenReturn(List.of(new RuleViolation("NOTE: Email address was not found",
        List.of(), RuleViolation.Severity.MESSAGE, null)));
    assertThat(service(false).approve(OA, USER).messages()).extracting(RuleViolation::key)
        .first().isEqualTo("NOTE: Email address was not found");
  }

  // ── reject ────────────────────────────────────────────────────────────

  @Test
  void rejectReasonIsRequiredAndBounded() {
    approver();
    assertThatThrownBy(() -> service(false).reject(OA, "  ", USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> {
          assertThat(e.getViolations().get(0).key()).isEqualTo("results.web.error.usr.cannot.be.blank.reject");
          assertThat(e.getViolations().get(0).args()).containsExactly("Reject Reason");
          assertThat(e.getViolations().get(0).field()).isEqualTo("rejectNote");
        });
    assertThatThrownBy(() -> service(false).reject(OA, "x".repeat(Amg210Service.REJECT_NOTE_MAX + 1), USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.error.amalgamation.reject.note.length"));
    assertThat(Amg210Service.REJECT_NOTE_MAX).isEqualTo(2000 - AmalgamationEngine.REJECT_PREFIX.length());
    verify(engine, never()).reject(anyLong(), any(), any());
  }

  @Test
  void rejectRunsTheEngineThenMailsWithTheListedOpeningsEvents() {
    previewer();
    when(engine.reject(NEW, "Too small", USER)).thenReturn(
        new AmalgamationEngine.RejectOutcome("IDIR\\SUB", List.of(1L, 2L), List.of()));
    when(dao.latestAuditEvent(1L)).thenReturn(11L);
    when(dao.latestAuditEvent(2L)).thenReturn(12L);
    when(mail.sendRejection(any(), any())).thenReturn(List.of());
    ApprovalOutcome out = service(false).reject(OA, "Too small", USER);
    ArgumentCaptor<AmalgamationMail.Decision> d = ArgumentCaptor.forClass(AmalgamationMail.Decision.class);
    verify(mail).sendRejection(d.capture(), eq(List.of(11L, 12L)));
    assertThat(d.getValue().note()).isEqualTo("Rejection Note: \nToo small");
    assertThat(d.getValue().approvedOrRejected()).isEqualTo("Rejected");
    assertThat(out.messages()).extracting(RuleViolation::key).containsExactly(
        "results.web.warning.amalgamation.rejection.success", "results.web.warning.save.success");
  }

  @Test
  void rejectNeedsTheNotApproveRule() {
    assertThatThrownBy(() -> service(false).reject(OA, "x", USER)).isInstanceOf(AccessDeniedException.class);
  }

  // ── pre-approve ───────────────────────────────────────────────────────

  @Test
  void preApproveSavesThePreviewKeyedByTheAmalgamation() {
    previewer();
    service(false).preApprove(OA, "fine", USER);
    verify(preApproval).preApprove(PreviewKey.amalgamation(OA), "fine", USER);
  }

  @Test
  void preApproveIsOnlyForPreviewersOfTheDistrictWithoutAnExistingOne() {
    approver();
    when(access.preview()).thenReturn(true);
    assertThatThrownBy(() -> service(false).preApprove(OA, "c", USER)).isInstanceOf(AccessDeniedException.class);

    org.mockito.Mockito.reset(access);
    previewer();
    UserContext other = new UserContext("IDIR\\P", "RESULTS_PREVIEW", true, 1111L, "D", "", "");
    assertThatThrownBy(() -> service(false).preApprove(OA, "c", other)).isInstanceOf(AccessDeniedException.class);

    when(preApproval.find(any())).thenReturn(Optional.of(
        new InboxPreApproval.Preview(3L, "IDIR\\P", null, null, 1L)));
    assertThatThrownBy(() -> service(false).preApprove(OA, "c", USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.already_preapproved"));
    verify(preApproval, never()).preApprove(any(), any(), any());
  }

  @Test
  void openingIdListJoinsWithCommaSpace() {
    assertThat(Amg210Service.idList(List.of(row(5, "Y"), row(6, "N")))).isEqualTo("5, 6");
  }
}
