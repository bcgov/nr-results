package ca.bc.gov.nrs.results.api.exception;

import java.util.List;

/**
 * Thrown when one or more legacy business rules reject a request. Mapped to
 * HTTP 422 by {@link RestExceptionHandler}, with every violation's legacy
 * message text resolved from the message bundles.
 *
 * <p>Legacy treated a {@code ~W} warning as blocking on most screens (and a
 * warning could roll a save back), so warnings travel in the same exception;
 * a service that must let warnings through filters them before throwing.
 */
public class BusinessRuleException extends RuntimeException {

  private final transient List<RuleViolation> violations;

  public BusinessRuleException(List<RuleViolation> violations) {
    super(violations == null || violations.isEmpty() ? "Business rule violation"
        : violations.get(0).key());
    this.violations = violations == null ? List.of() : List.copyOf(violations);
  }

  public BusinessRuleException(RuleViolation violation) {
    this(List.of(violation));
  }

  public List<RuleViolation> getViolations() {
    return violations;
  }
}
