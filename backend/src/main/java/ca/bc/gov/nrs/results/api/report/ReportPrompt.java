package ca.bc.gov.nrs.results.api.report;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One prompt of a report (a legacy JCRS input control), as declared in its {@code report.json}.
 *
 * @param name         the JRXML parameter it fills (case-sensitive)
 * @param label        the legacy input control label
 * @param type         see {@link PromptType}
 * @param multi        LIST only: multi-select (the parameter is a {@code java.util.Collection})
 * @param required     legacy "mandatory": a run without a value is refused (400)
 * @param options      LIST only: where the choices come from
 * @param defaultValue the value used when the request leaves the prompt out or blank (legacy input
 *                     control default); a comma list for a multi LIST
 */
public record ReportPrompt(
    String name,
    String label,
    PromptType type,
    boolean multi,
    boolean required,
    Options options,
    @JsonProperty("default") String defaultValue) {

  /**
   * The choices of a LIST prompt: exactly one of {@code sql} (a plain SQL query returning the
   * value in column 1 and the label in column 2, run with no binds) or {@code values} (a static
   * legacy list such as {@code lov_Yes_No}).
   */
  public record Options(String sql, List<PromptOption> values) {}
}
