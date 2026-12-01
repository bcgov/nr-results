package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.security.UserContext;

/**
 * The two {@code RESULTS_201_INBOX_SRCH} amendment procedures {@code RESULTS_108_FRPA_APP} called (plsql-catalog.md
 * "RESULTS_108_FRPA_APP.save" step 4 and ".approve" step 5). Implemented by the inbox amendment workflow (phase 8,
 * INBOX); the integrator binds it. Both run in the caller's transaction and throw
 * {@link ca.bc.gov.nrs.results.api.exception.BusinessRuleException} with the legacy keys, which rolls the 108 write
 * back (legacy appended them to {@code P_ERROR_MESSAGE} and Java rolled back).
 */
public interface ReliefAmendmentWorkflow {

  /**
   * {@code RESULTS_201_INBOX_SRCH.SUBMIT_AMENDMENT(opening, user, revision)}: the current amendment's
   * OPENING_AMENDMENT_HISTORY row gets submitted by / date, and the opening goes AMD -&gt; SUB (both revision + 1).
   * The 108 caller has already started the {@code SUB} audit event.
   *
   * @param openingRevisionCount OPENING.REVISION_COUNT as just read by the caller
   */
  void submitAmendment(long openingId, long openingRevisionCount, UserContext user);

  /**
   * {@code RESULTS_201_INBOX_SRCH.APPROVE_AMENDMENT(opening, user, revision)}: the full amendment approval (opening
   * SUB -&gt; APP, copy of the {@code _AMD} rows to live, history, milestones).
   *
   * @param openingRevisionCount OPENING.REVISION_COUNT as just read by the caller
   */
  void approveAmendment(long openingId, long openingRevisionCount, UserContext user);
}
