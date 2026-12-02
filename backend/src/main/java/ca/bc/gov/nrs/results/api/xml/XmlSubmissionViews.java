package ca.bc.gov.nrs.results.api.xml;

import java.time.Instant;
import java.util.List;

/** API views of XML submissions (docs/xml-submission.md "API"). */
public final class XmlSubmissionViews {

  private XmlSubmissionViews() {}

  /** One submission in the list. */
  public record Summary(
      long submissionId,
      String status,
      String statusDescription,
      boolean validationOnly,
      String submittedBy,
      String clientNumber,
      String districtCode,
      String fileName,
      int openingCount,
      Instant submittedAt,
      Instant completedAt,
      int attempts,
      Instant nextAttemptAt) {

    public static Summary of(XmlSubmissionSummary s) {
      return new Summary(s.submissionId(), s.status().name(), s.status().esfText(), s.validationOnly(),
          s.submittedBy(), s.clientNumber(), s.districtCode(), s.fileName(), s.openingCount(), s.submittedAt(),
          s.completedAt(), s.attempts(), s.nextAttemptAt());
    }

    public static Summary of(XmlSubmissionRecord r) {
      return of(r.summary());
    }
  }

  /** The list: rows newest first; {@code allUsers} when the caller sees every submitter's (ministry admin). */
  public record ListView(List<Summary> rows, boolean allUsers) {}

  /**
   * One submission with its outcome (null while not processed yet).
   *
   * @param helpBaseUrl base URL for {@code %helpURL:page:label%} tokens ("" = show the label only)
   */
  public record Detail(Summary summary, XmlSubmissionOutcome outcome, String helpBaseUrl) {}
}
