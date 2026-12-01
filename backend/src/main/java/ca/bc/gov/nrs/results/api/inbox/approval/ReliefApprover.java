package ca.bc.gov.nrs.results.api.inbox.approval;

import ca.bc.gov.nrs.results.api.security.UserContext;

/**
 * RESULTS_108_FRPA_APP approve (RESULTS108 Approve; inbox handleReliefApprove). Implemented by the screen that owns the approval (phase 8); called by that screen and by the
 * RESULTS201 inbox (row Approve and Approve Selected).
 *
 * <p>Runs in the caller's transaction (Approve Selected wraps each item in its own transaction, as legacy committed
 * each independently). Performs every server-side check legacy needed for the approval (role, district, status,
 * revision), the audit, and queues the legacy e-mail through
 * {@link ca.bc.gov.nrs.results.api.notification.ResultsMailer} (sent after commit). Anything the approval needs
 * beyond the id is read from the database.
 */
public interface ReliefApprover {

  /**
   * @param reliefApplicationId s.108 relief application id (SILV_RELIEF_APPLICATION_ID)
   * @throws ca.bc.gov.nrs.results.api.exception.BusinessRuleException with the legacy messages when refused
   */
  ApprovalOutcome approve(long reliefApplicationId, UserContext user);
}
