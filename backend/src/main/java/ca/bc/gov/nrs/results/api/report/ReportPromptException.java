package ca.bc.gov.nrs.results.api.report;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.List;

/**
 * A run refused because of its prompts (missing required value, bad number or date, a value not in
 * the list, an unsupported format). Same body as a business-rule failure (legacy message keys,
 * {@code field} = prompt name), but HTTP 400 (RestExceptionHandler).
 */
public class ReportPromptException extends BusinessRuleException {

  public ReportPromptException(List<RuleViolation> violations) {
    super(violations);
  }
}
