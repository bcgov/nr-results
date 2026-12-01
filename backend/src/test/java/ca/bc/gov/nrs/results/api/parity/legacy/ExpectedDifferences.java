package ca.bc.gov.nrs.results.api.parity.legacy;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The allow-list of deliberate differences: register rows of {@code docs/migration-plan.md} marked Fixed /
 * Change, each with a matching rule. A finding that matches a rule is reported as "expected" with its register
 * id instead of as a failure.
 *
 * <p>Resource {@code parity/expected-differences.json}: a list of rules. Every pattern is a Java regex that must
 * match the whole value (case-sensitive; prefix {@code (?i)} for case-insensitive); a missing pattern matches
 * anything.
 * <pre>
 * { "register": "R59", "screen": "315", "subject": null, "kind": "ORDER", "location": "P_RESULTS",
 *   "legacy": null, "modern": null, "note": "deterministic order (sort labels)" }
 * </pre>
 */
public final class ExpectedDifferences {

  public static final String RESOURCE = "parity/expected-differences.json";

  /** One allow-list rule. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Rule(String register, String screen, String subject, String kind, String location, String legacy,
      String modern, String note) {

    boolean matches(Finding f) {
      return full(screen, f.screen()) && full(subject, f.subject()) && full(kind, f.kind().name())
          && full(location, f.location())
          && full(legacy, f.legacy()) && full(modern, f.modern());
    }

    private static boolean full(String regex, String value) {
      return regex == null || Pattern.compile(regex, Pattern.DOTALL).matcher(value == null ? "" : value).matches();
    }
  }

  private final List<Rule> rules;

  public ExpectedDifferences(List<Rule> rules) {
    for (Rule r : rules) {
      if (r.register() == null || r.register().isBlank()) {
        throw new IllegalArgumentException("every allow-list rule needs a register id: " + r);
      }
    }
    this.rules = List.copyOf(rules);
  }

  public static ExpectedDifferences load() {
    try (InputStream in = ExpectedDifferences.class.getClassLoader().getResourceAsStream(RESOURCE)) {
      if (in == null) return new ExpectedDifferences(List.of());
      return new ExpectedDifferences(new ObjectMapper().readValue(in, new TypeReference<List<Rule>>() {}));
    } catch (IOException e) {
      throw new IllegalStateException("cannot read " + RESOURCE, e);
    }
  }

  public List<Rule> rules() {
    return rules;
  }

  /** The finding marked expected by the first matching rule, or unchanged. */
  public Finding classify(Finding f) {
    for (Rule r : rules) {
      if (r.matches(f)) return f.expected(r.register(), r.note());
    }
    return f;
  }

  public List<Finding> classify(List<Finding> findings) {
    List<Finding> out = new ArrayList<>(findings.size());
    findings.forEach(f -> out.add(classify(f)));
    return out;
  }
}
