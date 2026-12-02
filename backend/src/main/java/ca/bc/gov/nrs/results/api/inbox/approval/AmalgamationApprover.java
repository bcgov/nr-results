package ca.bc.gov.nrs.results.api.inbox.approval;

import ca.bc.gov.nrs.results.api.security.UserContext;

/**
 * RESULTS_210_AMALG_APP.MAINLINE('APPROVE') (RESULTS210 Approve; inbox handleAmalgamationApprove). Implemented by the screen that owns the approval (phase 8); called by that screen and by the
 * RESULTS201 inbox (row Approve and Approve Selected).
 *
 * <p>Runs in the caller's transaction (Approve Selected wraps each item in its own transaction, as legacy committed
 * each independently). Performs every server-side check legacy needed for the approval (role, district, status,
 * revision), the audit, and queues the legacy e-mail through
 * {@link ca.bc.gov.nrs.results.api.notification.ResultsMailer} (sent after commit). Anything the approval needs
 * beyond the id is read from the database.
 */
public interface AmalgamationApprover {

  /**
   * @param amalgamationId opening amalgamation id (OPENING_AMALGAMATION_ID)
   * @throws ca.bc.gov.nrs.results.api.exception.BusinessRuleException with the legacy messages when refused
   */
  ApprovalOutcome approve(long amalgamationId, UserContext user);
}
