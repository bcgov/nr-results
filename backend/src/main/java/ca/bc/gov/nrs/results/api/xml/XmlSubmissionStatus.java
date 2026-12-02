package ca.bc.gov.nrs.results.api.xml;

/**
 * Submission statuses legacy sent to ESF ({@code ResultsAgentConstants}, {@code ResultsStatusAgent.getSubmissionStatus};
 * docs/legacy/esf-submissions.md §3.4), now owned by this app.
 */
public enum XmlSubmissionStatus {
  /** Submitted: accepted for processing, or waiting for a retry after a recoverable error. */
  SUB("Submitted"),
  /** In progress (legacy defined it but never sent it; here: being processed). */
  PRO("InProgress"),
  /** No errors anywhere. */
  ACC("Accepted"),
  /** Errors, and at least one opening had none. */
  PTL("Partial"),
  /** Errors, and every opening failed (also file-level fatal errors). */
  REJ("Rejected");

  private final String esfText;

  XmlSubmissionStatus(String esfText) {
    this.esfText = esfText;
  }

  /** {@code ResultsAgentConstants.getESFStatusString}. */
  public String esfText() {
    return esfText;
  }

  public boolean isFinal() {
    return this == ACC || this == PTL || this == REJ;
  }
}
