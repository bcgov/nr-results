package ca.bc.gov.nrs.results.api.security;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Per-opening write fence. Call {@link #assertCanUpdateOpening} at the top of
 * every service method that writes an opening or anything under it (update
 * includes delete), after the {@code @PreAuthorize} role gate.
 *
 * <p>Fails closed: any error while loading facts denies the write.
 */
@Component
public class ResultsAccessGuard {

  private static final Logger log = LoggerFactory.getLogger(ResultsAccessGuard.class);

  /** Legacy key for a licensee touching another licensee's opening. */
  static final String NOT_AUTHORIZED_KEY = "results.error.opening.licensee";

  private final OpeningAccessDao dao;

  public ResultsAccessGuard(OpeningAccessDao dao) {
    this.dao = dao;
  }

  /** Throws a 422 rule violation unless USER_CAN_UPDATE_OPENING would return TRUE. */
  public void assertCanUpdateOpening(long openingId, UserContext user) {
    if (!canUpdateOpening(openingId, user)) {
      throw new BusinessRuleException(RuleViolation.error(NOT_AUTHORIZED_KEY));
    }
  }

  /** Non-throwing variant, for UI flags. */
  public boolean canUpdateOpening(long openingId, UserContext user) {
    try {
      return OpeningAccessRules.canUpdate(user, dao.updateFacts(openingId, user));
    } catch (RuntimeException ex) {
      log.warn("Opening {} access check failed; denying", openingId, ex);
      return false;
    }
  }
}
