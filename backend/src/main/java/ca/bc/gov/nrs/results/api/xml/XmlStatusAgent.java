package ca.bc.gov.nrs.results.api.xml;

import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Legacy {@code agents/resultsagent/ResultsStatusAgent} (docs/legacy/esf-submissions.md §3.4, §3.5): the submission
 * status and the status message text that ESF stored and e-mailed.
 *
 * <p>The error reporter tree came from the external {@code vixb} library; this port assumes, as the processors show,
 * one top-level reporter (pre-parse errors), one sub-reporter each for the ESF metadata and the RESULTS metadata,
 * then one per {@code rst:Opening} in file order. Legacy chopped messages over 2000 characters into several ESF
 * status messages; the whole text is stored here.
 */
@Component
public class XmlStatusAgent {

  public static final String MSG_VALIDATION_SUCCESS = "opening-validation-success";
  public static final String MSG_PROCESS_SUCCESS = "opening-processing-success";
  public static final String MSG_VALIDATION_FAILURE = "opening-validation-failure";
  public static final String MSG_PROCESS_FAILURE_RECOVERABLE = "opening-processing-failure-recoverable";
  public static final String MSG_PROCESS_FAILURE_NONRECOVERABLE = "opening-processing-failure-nonrecoverable";
  public static final String MSG_GML_FAILURE = "opening-gml-failure";

  private final XmlMessageRenderer renderer;
  private final XmlHelpUrlProcessor helpUrls;

  public XmlStatusAgent(XmlMessageRenderer renderer, XmlHelpUrlProcessor helpUrls) {
    this.renderer = renderer;
    this.helpUrls = helpUrls;
  }

  /**
   * One opening's reporter: rendered messages per legacy category.
   *
   * @param label       {@code ErrorKeyGenerator.getKey(opening)}
   * @param gml         GML validator errors
   * @param validation  validation errors (spatial validate-and-fix, *_VALIDATION packages)
   * @param application application processing errors (accumulate/process/security)
   * @param recoverable a recoverable application error
   */
  public record OpeningReport(String label, List<String> gml, List<String> validation, List<String> application,
      boolean recoverable) {

    public boolean hasErrors() {
      return !gml.isEmpty() || !validation.isEmpty() || !application.isEmpty();
    }
  }

  /**
   * The whole submission.
   *
   * @param topLevel  pre-parse errors (user, schema, database, roles): when present nothing else is reported
   * @param metadata  RESULTS metadata errors (district, submission start)
   * @param openings  opening reporters in file order
   * @param recoverable a recoverable error outside the openings (legacy kept the message on the queue)
   */
  public record Report(long submissionId, boolean validationOnly, List<String> topLevel, List<String> metadata,
      List<OpeningReport> openings, boolean recoverable) {}

  /** {@code getSubmissionStatus}. */
  public XmlSubmissionStatus status(Report r) {
    boolean anyErrors = !r.topLevel().isEmpty() || !r.metadata().isEmpty()
        || r.openings().stream().anyMatch(OpeningReport::hasErrors);
    if (!anyErrors && !r.recoverable()) return XmlSubmissionStatus.ACC;
    if (r.recoverable() || r.openings().stream().anyMatch(OpeningReport::recoverable)) return XmlSubmissionStatus.SUB;
    boolean allFailed = r.openings().stream().allMatch(OpeningReport::hasErrors);
    return allFailed ? XmlSubmissionStatus.REJ : XmlSubmissionStatus.PTL;
  }

  /** {@code getOpeningMessageKey}: by severity, application, then validation, then GML. */
  public static String messageKey(OpeningReport o, boolean validationOnly) {
    if (o.hasErrors()) {
      if (!o.application().isEmpty()) {
        return o.recoverable() ? MSG_PROCESS_FAILURE_RECOVERABLE : MSG_PROCESS_FAILURE_NONRECOVERABLE;
      }
      return o.validation().isEmpty() ? MSG_GML_FAILURE : MSG_VALIDATION_FAILURE;
    }
    return validationOnly ? MSG_VALIDATION_SUCCESS : MSG_PROCESS_SUCCESS;
  }

  /** The text of a message key ({@code messageProperties.getProperty}). */
  public String keyText(String key) {
    return renderer.agentText(key);
  }

  /** {@code buildStatusMessage}: plain text with {@code \n}. */
  public String text(Report r) {
    StringBuilder sb = new StringBuilder("Outcome of submission: ").append(r.submissionId()).append(':');
    if (!r.topLevel().isEmpty()) {
      compose(sb, List.of(), List.of(), r.topLevel());
      return sb.toString();
    }
    // ESF submissionMetadata reporter (never has errors), then the RESULTS metadata reporter.
    sb.append('\n');
    compose(sb, List.of(), List.of(), r.metadata());
    sb.append('\n');
    for (OpeningReport o : r.openings()) {
      sb.append(o.label()).append('\n').append(keyText(messageKey(o, r.validationOnly()))).append('\n');
      compose(sb, o.gml(), o.validation(), o.application());
      sb.append('\n');
    }
    return sb.toString();
  }

  /** What ESF received: {@code \n} to {@code <BR>}, then help-URL replacement. */
  public String html(String text) {
    return helpUrls.process(text.replace("\n", "<BR>"));
  }

  /** {@code composeErrors}: GML, then validation, then application errors, one per line. */
  private static void compose(StringBuilder sb, List<String> gml, List<String> validation, List<String> application) {
    gml.forEach(e -> sb.append(e).append('\n'));
    validation.forEach(e -> sb.append(e).append('\n'));
    application.forEach(e -> sb.append(e).append('\n'));
  }
}
