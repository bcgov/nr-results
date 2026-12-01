package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.ArrayList;
import java.util.List;
import java.util.StringTokenizer;

/**
 * Legacy {@code P_ERROR_MESSAGE} text ({@code key[:arg,arg][,~W];...}) to violations, exactly as
 * {@code PackageErrorMessageParser} / {@code PackageErrorMessage} split it (nr-results
 * {@code ca/bc/gov/mof/sil/webade/db}): tokens on {@code ;} then the key up to the first {@code :}, then arguments
 * on {@code ,} (empty tokens skipped, nothing trimmed); a {@code ~M / ~E / ~W} argument sets the severity.
 *
 * <p>{@link AtuValidator} accumulates its errors as this text, like the package did, so that legacy's missing
 * {@code ;} after the pruning range key (V9.00850 body 1802) has the same visible effect: the next error is glued
 * into the range's third argument instead of being shown on its own.
 */
public final class AtuLegacyErrors {

  private AtuLegacyErrors() {}

  public static List<RuleViolation> parse(String raw) {
    List<RuleViolation> out = new ArrayList<>();
    if (raw == null || raw.isEmpty()) return out;
    StringTokenizer errors = new StringTokenizer(raw, ";");
    while (errors.hasMoreTokens()) out.add(token(errors.nextToken()));
    return out;
  }

  private static RuleViolation token(String t) {
    int colon = t.indexOf(':');
    if (colon < 0) return RuleViolation.error(t);
    String key = t.substring(0, colon);
    List<String> args = new ArrayList<>();
    RuleViolation.Severity severity = RuleViolation.Severity.ERROR;
    StringTokenizer tk = new StringTokenizer(t.substring(colon + 1), ",");
    while (tk.hasMoreTokens()) {
      String a = tk.nextToken();
      if (a.startsWith("~")) {
        severity = switch (a) {
          case "~M" -> RuleViolation.Severity.MESSAGE;
          case "~W" -> RuleViolation.Severity.WARNING;
          default -> RuleViolation.Severity.ERROR;
        };
      } else {
        args.add(a);
      }
    }
    return new RuleViolation(key, args, severity, null);
  }
}
