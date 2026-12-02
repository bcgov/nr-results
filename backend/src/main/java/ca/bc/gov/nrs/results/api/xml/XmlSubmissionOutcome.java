package ca.bc.gov.nrs.results.api.xml;

import java.time.Instant;
import java.util.List;

/**
 * The stored processing outcome ({@code xml-submissions/<id>/outcome.json}): the per-opening result and messages that
 * legacy only ever sent to ESF in the status message (docs/legacy/esf-submissions.md §3.5, §4), and the openings
 * legacy would have sent to the rendering and SEA agents (§11.1) for phase 10.
 *
 * @param submissionId   the submission
 * @param status         final status (or SUB while a retry is pending)
 * @param statusText     the ESF status message exactly as {@code ResultsStatusAgent} built it: plain text with
 *                       {@code \n} and {@code %helpURL:...%} tokens
 * @param statusHtml     the same after legacy's {@code \n} to {@code <BR>} and help-URL replacement (what ESF got)
 * @param fileMessages   file-level messages (pre-parse, metadata, retries), rendered
 * @param openings       one per {@code rst:Opening}, in file order
 * @param recoverable    the last attempt ended in a recoverable error (legacy NOTIFY_ADMIN)
 * @param completedAt    when this outcome was written
 */
public record XmlSubmissionOutcome(
    long submissionId,
    XmlSubmissionStatus status,
    String statusText,
    String statusHtml,
    List<String> fileMessages,
    List<Opening> openings,
    boolean recoverable,
    Instant completedAt) {

  public XmlSubmissionOutcome {
    fileMessages = fileMessages == null ? List.of() : List.copyOf(fileMessages);
    openings = openings == null ? List.of() : List.copyOf(openings);
  }

  /**
   * One opening's result.
   *
   * @param index        1-based position in the file
   * @param openingId    resolved OPENING_ID (null when resolution did not happen or failed)
   * @param openingLabel legacy {@code ErrorKeyGenerator.getKey(opening)}
   * @param messageKey   legacy message key ({@code opening-processing-success}, ...)
   * @param messageText  its text
   * @param accepted     no message: the opening was posted (or, validation-only, would have been)
   * @param messages     rendered messages in legacy order (GML, validation, application)
   * @param wouldRender  map/SEA work legacy would have queued after commit (§11.1); empty unless posted
   */
  public record Opening(
      int index,
      Long openingId,
      String openingLabel,
      String messageKey,
      String messageText,
      boolean accepted,
      List<Message> messages,
      List<RenderTarget> wouldRender) {

    public Opening {
      messages = messages == null ? List.of() : List.copyOf(messages);
      wouldRender = wouldRender == null ? List.of() : List.copyOf(wouldRender);
    }
  }

  /** One rendered message: kind GML / VALIDATION / PROCESSING, and the legacy text. */
  public record Message(String kind, String text) {}

  /**
   * One {@code ModelConverter} agent message (§11.1): {@code OPENING} (opening definition with geometry),
   * {@code ACTIVITY} (one per activity or disturbance with geometry), {@code FORESTCOVER} (one when any polygon has
   * geometry).
   *
   * @param formType OPENING / ACTIVITY / FORESTCOVER
   * @param feature  the XML feature (OpeningDefinition, SilviculturalActivity, Disturbance, ForestCoverPolygon)
   * @param position 1-based position of that feature type in the opening (ACTIVITY), else 0
   * @param label    legacy key text of the feature
   * @param action   submitted actionCode (FORESTCOVER: I, as legacy)
   */
  public record RenderTarget(String formType, String feature, int position, String label, String action) {}
}
