package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** RESULTS_505_STDS_PROPOSAL.SUBMIT in Java (505 Submit and the inbox Submit of a DFT Standards row). */
class StandardsRegimeSubmitTest {

  StandardsRegimeDao dao = mock(StandardsRegimeDao.class);
  StandardsRegimeReader reader = mock(StandardsRegimeReader.class);
  AuditService audit = mock(AuditService.class);
  @SuppressWarnings("unchecked")
  ObjectProvider<MailNotifier> mail = mock(ObjectProvider.class);
  StandardsRegimeDecisions decisions;

  static final Caller UPDATER = Std505ButtonsTest.caller(Std505ButtonsTest.D10, ResultsRoles.UPDATE);
  static final Map<String, Object> ROW = Map.of("STANDARDS_REGIME_ID", 5L);

  void given(String status, StandardsRegimeView.Layers layers) {
    when(reader.facts(5L)).thenReturn(StandardsRegimeDecisionsTest.facts(status));
    when(dao.layers(5L)).thenReturn(layers);
  }

  @BeforeEach
  void setUp() {
    decisions = new StandardsRegimeDecisions(dao, reader, audit, new WebadeActions(), mail);
    given("DFT", Std505ServiceTest.SINGLE);
    when(dao.lockRow(5L)).thenReturn(ROW);
    when(dao.readRow(5L)).thenReturn(ROW);
  }

  @Test
  void submitAuditsFirstThenSetsSubWithTheRevision() {
    when(dao.submit(5L, 3L, "IDIR\\A")).thenReturn(1);
    ApprovalOutcome out = decisions.submit(5L, 3L, UPDATER);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("SUB");
    assertThat(ev.getValue().description()).isEqualTo("Standard is submitted for review.");
    assertThat(ev.getValue().regimeStatus()).isEqualTo("SUB");
    verify(audit).record("STANDARDS_REGIME", "U", ROW, ROW);
    assertThat(out.messages()).extracting(r -> r.key()).containsExactly("results.web.warning.submit.success");
  }

  @Test
  void submitIsRefusedUnlessDraftWithALayerAndOwnedByTheCaller() {
    given("SUB", Std505ServiceTest.SINGLE);
    assertThatThrownBy(() -> decisions.submit(5L, 3L, UPDATER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations().get(0).key()).isEqualTo(StandardsRegimeDecisions.SUBMIT_REFUSED));
    given("DFT", Std505ServiceTest.NONE);
    assertThatThrownBy(() -> decisions.submit(5L, 3L, UPDATER)).isInstanceOf(BusinessRuleException.class);
    given("DFT", Std505ServiceTest.SINGLE);
    assertThatThrownBy(() -> decisions.submit(5L, 3L, Std505ServiceTest.OTHER))
        .isInstanceOf(BusinessRuleException.class);
    verify(dao, never()).submit(anyLong(), anyLong(), anyString());
  }

  @Test
  void aStaleSubmitIsRefused() {
    when(dao.submit(5L, 2L, "IDIR\\A")).thenReturn(0);
    assertThatThrownBy(() -> decisions.submit(5L, 2L, UPDATER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations().get(0).args()).containsExactly("RESULTS_505_STDS_PROPOSAL", "SUBMIT",
            "STANDARDS_REGIME"));
  }

  @Test
  void theInboxSubmitUsesTheStoredRevision() {
    when(dao.submit(any(Long.class), any(Long.class), any())).thenReturn(1);
    StandardsRegimeDecisions spy = org.mockito.Mockito.spy(decisions);
    org.mockito.Mockito.doReturn(UPDATER).when(spy).currentCaller(any());
    spy.submit(5L, Std505ButtonsTest.D10);
    verify(dao).submit(5L, 3L, "IDIR\\A");
  }
}
