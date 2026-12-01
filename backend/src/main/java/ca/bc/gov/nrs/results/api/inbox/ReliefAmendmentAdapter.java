package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.opening.relief.ReliefAmendmentWorkflow;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.security.UserContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Binds RESULTS108's {@link ReliefAmendmentWorkflow} to the bare amendment procedures it called
 * ({@code RESULTS_201_INBOX_SRCH.SUBMIT_AMENDMENT} / {@code APPROVE_AMENDMENT}): the row changes only, under the SUB
 * or APP event RESULTS108 already started, with no status check, key check, extra event or e-mail.
 */
@Component
public class ReliefAmendmentAdapter implements ReliefAmendmentWorkflow {

  private final Ssu310Service submit;
  private final AmendmentWorkflow approve;

  public ReliefAmendmentAdapter(Ssu310Service submit, AmendmentWorkflow approve) {
    this.submit = submit;
    this.approve = approve;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void submitAmendment(long openingId, long openingRevisionCount, UserContext user) {
    submit.submitAmendmentRows(openingId, submit.currentAmendmentNumber(openingId), openingRevisionCount, user);
  }

  /** Legacy APPROVE_AMENDMENT ignored the revision ({@code p_revision_count} unused on this path). */
  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void approveAmendment(long openingId, long openingRevisionCount, UserContext user) {
    approve.approveAmendmentRows(openingId, approve.currentAmendmentNumber(openingId), user);
  }
}
