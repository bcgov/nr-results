package ca.bc.gov.nrs.results.api.inbox.approval;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.List;

/**
 * Result of one approval: the legacy success/warning messages the screen shows (e.g.
 * {@code results.web.warning.amalgamation.approval.success}). Failures are thrown as
 * {@link ca.bc.gov.nrs.results.api.exception.BusinessRuleException}.
 */
public record ApprovalOutcome(List<RuleViolation> messages) {

  public ApprovalOutcome {
    messages = messages == null ? List.of() : List.copyOf(messages);
  }

  public static ApprovalOutcome none() {
    return new ApprovalOutcome(List.of());
  }
}
