package ca.bc.gov.nrs.results.api.inbox;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.security.UserContext;
import org.junit.jupiter.api.Test;

class ReliefAmendmentAdapterTest {

  private final Ssu310Service submit = mock(Ssu310Service.class);
  private final AmendmentWorkflow approve = mock(AmendmentWorkflow.class);
  private final ReliefAmendmentAdapter adapter = new ReliefAmendmentAdapter(submit, approve);
  private final UserContext user = mock(UserContext.class);

  @Test
  void submitRunsOnlyTheBareRowChangesAtTheCallersRevision() {
    when(submit.currentAmendmentNumber(42L)).thenReturn(3);
    adapter.submitAmendment(42L, 7L, user);
    verify(submit).currentAmendmentNumber(42L);
    verify(submit).submitAmendmentRows(42L, 3, 7L, user);
    verifyNoMoreInteractions(submit, approve);
  }

  @Test
  void approveRunsOnlyTheBareApprovalUnderTheCallersEvent() {
    when(approve.currentAmendmentNumber(42L)).thenReturn(3);
    adapter.approveAmendment(42L, 7L, user);
    verify(approve).currentAmendmentNumber(42L);
    verify(approve).approveAmendmentRows(42L, 3, user);
    verifyNoMoreInteractions(submit, approve);
  }
}
