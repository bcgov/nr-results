package ca.bc.gov.nrs.results.api.validation;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.ArrayList;
import java.util.List;

/** Collects violations in order and throws them together, as legacy FormValidator showed them. */
public final class Violations {

  private final List<RuleViolation> list = new ArrayList<>();

  public Violations add(RuleViolation v) {
    if (v != null) list.add(v);
    return this;
  }

  public boolean isEmpty() {
    return list.isEmpty();
  }

  public void throwIfAny() {
    if (!list.isEmpty()) throw new BusinessRuleException(List.copyOf(list));
  }
}
