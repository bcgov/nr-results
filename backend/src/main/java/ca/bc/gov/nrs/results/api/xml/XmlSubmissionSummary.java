package ca.bc.gov.nrs.results.api.xml;

import java.time.Instant;

/**
 * One row of the submission index ({@code xml-submissions/index.json}): the list screen and the retry sweep read it
 * instead of listing the bucket. Kept in step with {@link XmlSubmissionRecord#summary()}.
 */
public record XmlSubmissionSummary(
    long submissionId,
    XmlSubmissionStatus status,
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
}
