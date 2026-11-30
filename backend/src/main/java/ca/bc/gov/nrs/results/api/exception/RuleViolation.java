package ca.bc.gov.nrs.results.api.exception;

import java.util.List;

/**
 * One business-rule failure, in the shape legacy RESULTS used: a message key
 * from {@code messages/legacy.properties} (legacy ApplicationResources) plus
 * positional arguments, and a severity.
 *
 * <p>Legacy PL/SQL returned these as {@code key[:arg...]~E|~W|~M} tokens in
 * {@code P_ERROR_MESSAGE}; the Java layer resolved the key against
 * ApplicationResources. Keeping the same keys keeps the exact user-facing text.
 *
 * @param key      legacy message key, e.g. {@code results.web.error.activity.total_planted.exceeds.nar}
 * @param args     positional {@code {0}}, {@code {1}}… arguments
 * @param severity {@link Severity#ERROR} or {@link Severity#WARNING}
 * @param field    optional request field the rule is about (for inline UI errors)
 */
public record RuleViolation(String key, List<String> args, Severity severity, String field) {

  /** Legacy {@code ~E} / {@code ~W} / {@code ~M}. */
  public enum Severity { ERROR, WARNING, MESSAGE }

  public RuleViolation {
    args = args == null ? List.of() : List.copyOf(args);
    severity = severity == null ? Severity.ERROR : severity;
  }

  public static RuleViolation error(String key, String... args) {
    return new RuleViolation(key, List.of(args), Severity.ERROR, null);
  }

  public static RuleViolation fieldError(String field, String key, String... args) {
    return new RuleViolation(key, List.of(args), Severity.ERROR, field);
  }

  public static RuleViolation warning(String key, String... args) {
    return new RuleViolation(key, List.of(args), Severity.WARNING, null);
  }
}
