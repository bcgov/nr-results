package ca.bc.gov.nrs.results.api.xml;

import java.time.Instant;
import java.util.List;

/**
 * The stored submission record ({@code xml-submissions/<id>/submission.json}; docs/xml-submission.md "Storage"):
 * what ESF kept about a submission (docs/legacy/esf-submissions.md §4) plus the submitter snapshot processing needs.
 * No database table: binding decision (phase 9 contracts).
 *
 * @param submissionId    RESULTS_SUBMISSION_ID (never 0)
 * @param status          SUB / PRO / ACC / PTL / REJ
 * @param validationOnly  {@code validationIndicator=true}
 * @param submittedBy     {@code DIRECTORY\ACCOUNT}, upper case
 * @param submitterName   display name from the token
 * @param submitterEmail  e-mail from the token (fallback recipient)
 * @param contactEmail    {@code esf:emailAddress} of the file (legacy outcome e-mail recipient), {@code mailto:} removed
 * @param idir            IDIR (legacy WebADE user type GOVERNMENT)
 * @param grants          RESULTS grants at upload
 * @param effectiveRole   highest main role
 * @param ministry        online {@code isMinistryUser}
 * @param userOrgUnitNo   user's default org unit (legacy {@code getUsersDefaultOrgUnit}; null = licensee)
 * @param userOrgLevel    its ORG_LEVEL_CODE
 * @param clientNumber    resolved submitting client (§12.4, S1), null for none
 * @param clientLocnCode  its location
 * @param districtCode    {@code SubmissionMetadata/districtCode}
 * @param submittedClientCode {@code SubmissionMetadata/clientCode} as submitted
 * @param fileName        uploaded file name (cleaned)
 * @param fileSize        bytes
 * @param openingCount    {@code rst:Opening} elements in the file
 * @param submittedAt     upload accepted (legacy {@code dateSent} / {@code submission_timestamp})
 * @param startedAt       last processing start
 * @param completedAt     final status time
 * @param attempts        processing attempts so far
 * @param nextAttemptAt   earliest retry after a recoverable error (null: now)
 * @param lastError       last recoverable error (for support; not shown to licensees)
 */
public record XmlSubmissionRecord(
    long submissionId,
    XmlSubmissionStatus status,
    boolean validationOnly,
    String submittedBy,
    String submitterName,
    String submitterEmail,
    String contactEmail,
    boolean idir,
    List<XmlGrant> grants,
    String effectiveRole,
    boolean ministry,
    Long userOrgUnitNo,
    String userOrgLevel,
    String clientNumber,
    String clientLocnCode,
    String districtCode,
    String submittedClientCode,
    String fileName,
    long fileSize,
    int openingCount,
    Instant submittedAt,
    Instant startedAt,
    Instant completedAt,
    int attempts,
    Instant nextAttemptAt,
    String lastError) {

  public XmlSubmissionRecord {
    grants = grants == null ? List.of() : List.copyOf(grants);
  }

  public XmlSubmissionRecord started(Instant at) {
    return new XmlSubmissionRecord(submissionId, XmlSubmissionStatus.PRO, validationOnly, submittedBy, submitterName,
        submitterEmail, contactEmail, idir, grants, effectiveRole, ministry, userOrgUnitNo, userOrgLevel, clientNumber,
        clientLocnCode, districtCode, submittedClientCode, fileName, fileSize, openingCount, submittedAt, at, null,
        attempts + 1, null, lastError);
  }

  public XmlSubmissionRecord retryLater(Instant next, String error) {
    return new XmlSubmissionRecord(submissionId, XmlSubmissionStatus.SUB, validationOnly, submittedBy, submitterName,
        submitterEmail, contactEmail, idir, grants, effectiveRole, ministry, userOrgUnitNo, userOrgLevel, clientNumber,
        clientLocnCode, districtCode, submittedClientCode, fileName, fileSize, openingCount, submittedAt, startedAt,
        null, attempts, next, error);
  }

  public XmlSubmissionRecord completed(XmlSubmissionStatus finalStatus, Instant at, String error) {
    return new XmlSubmissionRecord(submissionId, finalStatus, validationOnly, submittedBy, submitterName,
        submitterEmail, contactEmail, idir, grants, effectiveRole, ministry, userOrgUnitNo, userOrgLevel, clientNumber,
        clientLocnCode, districtCode, submittedClientCode, fileName, fileSize, openingCount, submittedAt, startedAt,
        at, attempts, null, error);
  }

  /** The index row for this record. */
  public XmlSubmissionSummary summary() {
    return new XmlSubmissionSummary(submissionId, status, validationOnly, submittedBy, clientNumber, districtCode,
        fileName, openingCount, submittedAt, completedAt, attempts, nextAttemptAt);
  }
}
