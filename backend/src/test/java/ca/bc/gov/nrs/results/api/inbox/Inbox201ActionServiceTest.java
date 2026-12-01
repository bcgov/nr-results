package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.AmalgamationApprover;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.inbox.approval.ReliefApprover;
import ca.bc.gov.nrs.results.api.inbox.approval.StandardsApprover;
import ca.bc.gov.nrs.results.api.opening.relief.ReliefApproval;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeDecisions;
import ca.bc.gov.nrs.results.api.opening.amalgamation.Amg210Service;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class Inbox201ActionServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 5L, "D", "", "");

  private final AmendmentWorkflow wf = mock(AmendmentWorkflow.class);
  private final InboxPreApproval pre = mock(InboxPreApproval.class);
  private final Inbox201ActionDao dao = mock(Inbox201ActionDao.class);
  private final Inbox201SearchService search = mock(Inbox201SearchService.class);
  private final AmalgamationApprover amalg = mock(AmalgamationApprover.class);
  private final StandardsApprover stds = mock(StandardsApprover.class);
  private final ReliefApprover relief = mock(ReliefApprover.class);
  private final Amg210Service amgService = mock(Amg210Service.class);
  private final PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
  private final StaticMessageSource messages = new StaticMessageSource();
  private final Inbox201ActionService service;

  @SuppressWarnings("unchecked")
  private final StandardsRegimeDecisions stdDecisions = mock(StandardsRegimeDecisions.class);
  private final ReliefApproval reliefDecisions = mock(ReliefApproval.class);

  Inbox201ActionServiceTest() {
    TransactionStatus st = new SimpleTransactionStatus();
    when(tm.getTransaction(any())).thenReturn(st);
    ObjectProvider<AmalgamationApprover> pa = mock(ObjectProvider.class);
    ObjectProvider<StandardsApprover> ps = mock(ObjectProvider.class);
    ObjectProvider<ReliefApprover> pr = mock(ObjectProvider.class);
    when(pa.getIfAvailable()).thenReturn(amalg);
    when(ps.getIfAvailable()).thenReturn(stds);
    when(pr.getIfAvailable()).thenReturn(null);
    messages.addMessage("k.ok", java.util.Locale.CANADA, "Approved.");
    messages.addMessage("k.bad", java.util.Locale.CANADA, "Refused.");
    ObjectProvider<Amg210Service> pg = mock(ObjectProvider.class);
    when(pg.getIfAvailable()).thenReturn(amgService);
    ObjectProvider<StandardsRegimeDecisions> psr = mock(ObjectProvider.class);
    when(psr.getIfAvailable()).thenReturn(stdDecisions);
    ObjectProvider<ReliefApproval> prr = mock(ObjectProvider.class);
    when(prr.getIfAvailable()).thenReturn(reliefDecisions);
    service = new Inbox201ActionService(wf, pre, dao, search, pa, ps, pr, pg, psr, prr, tm, messages);
  }

  static Inbox201Item item(String type, Long opening, Long stds, Long amalg, Long relief) {
    return new Inbox201Item(type, opening, 2L, stds, relief, amalg, 7L);
  }

  private void caller(Set<String> buttons) {
    when(search.caller(any(), eq(false))).thenReturn(new Inbox201ButtonRules.Caller(
        a -> buttons.contains(a.substring(a.indexOf('/') + 1)), false, true, "5", Set.of("5"), false));
  }

  @Test
  void approveSelectedCommitsEachItemAndGoesOnAfterAFailure() {
    when(wf.approveAmendment(1L, 7L, USER)).thenReturn(List.of(UiMessage.info("Save successful.")));
    when(amalg.approve(9L, USER)).thenThrow(new BusinessRuleException(RuleViolation.error("k.bad")));
    when(stds.approve(3L, USER)).thenReturn(new ApprovalOutcome(List.of(RuleViolation.warning("k.ok"))));

    Inbox201ActionResult r = service.approveSelected(List.of(item("Amendment", 1L, null, null, null),
        item("Amalgamate", 8L, null, 9L, null), item("Standards", null, 3L, null, null),
        item("Relief", 4L, null, null, 6L)), USER);

    assertThat(r.items()).extracting(Inbox201ActionResult.ItemResult::approved)
        .containsExactly(true, false, true, false);
    assertThat(r.messages()).extracting(UiMessage::text).containsExactly("Save successful.",
        "Amalgamate 8: Refused.", "Approved.", "Relief 6: System Error. Contact Support."
            + Inbox201ActionService.NOT_AVAILABLE);
    verify(tm, org.mockito.Mockito.times(2)).commit(any());
    verify(tm, org.mockito.Mockito.times(2)).rollback(any());
  }

  @Test
  void rejectDispatchesByType() {
    when(stdDecisions.reject(3L, "n", USER)).thenReturn(ApprovalOutcome.none());
    service.reject(item("Standards", null, 3L, null, null), "n", USER);
    verify(stdDecisions).reject(3L, "n", USER);
    when(reliefDecisions.reject(6L, "n", USER)).thenReturn(ApprovalOutcome.none());
    service.reject(item("Relief", 5L, null, null, 6L), "n", USER);
    verify(reliefDecisions).reject(6L, "n", USER);
    service.reject(item("Amendment", 1L, null, null, null), "n", USER);
    verify(wf).rejectAmendment(1L, 7L, "n", USER);
    when(amgService.reject(9L, "n", USER)).thenReturn(ApprovalOutcome.none());
    service.reject(item("Amalgamate", 8L, null, 9L, null), "n", USER);
    verify(amgService).reject(9L, "n", USER);
  }

  @Test
  void acceptAndDeleteAreForOpeningRowsOnly() {
    when(search.caller(any(), eq(false))).thenReturn(new Inbox201ButtonRules.Caller(a -> true, true, false, "5",
        Set.of("5"), false));
    service.accept(item("Opening", 1L, null, null, null), USER);
    verify(wf).acceptDraft(1L, 7L, true, USER);
    assertThatThrownBy(() -> service.delete(item("Amendment", 1L, null, null, null), USER))
        .isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void standardsSubmitRunsTheRegimeSubmit() {
    when(stdDecisions.submit(3L, USER)).thenReturn(new ApprovalOutcome(List.of(RuleViolation.warning("k.ok"))));
    Inbox201ActionResult r = service.submit(item("Standards", null, 3L, null, null), USER);
    verify(stdDecisions).submit(3L, USER);
    assertThat(r.messages()).extracting(UiMessage::text).containsExactly("Approved.");
  }

  @Test
  void preApproveChecksTheButtonRuleOnTheServer() {
    caller(Set.of("Pre-Approve"));
    when(dao.state(any())).thenReturn(new Inbox201ActionDao.ItemState(List.of(5L), "SUB"));
    service.preApprove(item("Amendment", 1L, null, null, null), "c", USER);
    verify(pre).preApprove(PreviewKey.amendment(1L, 2L), "c", USER);

    when(dao.state(any())).thenReturn(new Inbox201ActionDao.ItemState(List.of(6L), "SUB"));
    assertThatThrownBy(() -> service.preApprove(item("Relief", 1L, null, null, 4L), "c", USER))
        .isInstanceOf(BusinessRuleException.class);
    when(dao.state(any())).thenReturn(new Inbox201ActionDao.ItemState(List.of(5L), "AMD"));
    assertThatThrownBy(() -> service.preApprove(item("Amendment", 1L, null, null, null), "c", USER))
        .isInstanceOf(BusinessRuleException.class);
    caller(Set.of("Pre-Approve", "Approve"));
    when(dao.state(any())).thenReturn(new Inbox201ActionDao.ItemState(List.of(5L), "SUB"));
    assertThatThrownBy(() -> service.preApprove(item("Amendment", 1L, null, null, null), "c", USER))
        .isInstanceOf(BusinessRuleException.class);
    verify(pre).preApprove(any(), any(), any());
  }

  @Test
  void approveOfAnOpeningRowIsTheWrongType() {
    assertThatThrownBy(() -> service.approve(item("Opening", 1L, null, null, null), USER))
        .isInstanceOf(BusinessRuleException.class);
    verify(wf, never()).approveAmendment(anyLong(), any(), any());
  }
}
