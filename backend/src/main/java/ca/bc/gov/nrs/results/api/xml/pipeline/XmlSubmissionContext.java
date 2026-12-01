package ca.bc.gov.nrs.results.api.xml.pipeline;

import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDateTime;

/**
 * One uploaded XML submission (legacy ESF submission): what {@code RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA} put
 * in {@code RESULTS_XML_SUBMISSION_TEMP} plus the agent's identity and client resolution
 * (docs/legacy/esf-submissions.md §3, §5 "user_submission_data", §12). Built by the submission infrastructure
 * (phase 9) before any opening is processed; immutable.
 *
 * @param submissionId        RESULTS_SUBMISSION_ID stamped on every row (never 0: 0 is ROSC)
 * @param user                the submitter (WebADE-equivalent roles and organisations)
 * @param submittedBy         {@code DIRECTORY\ACCOUNT}, upper case (legacy {@code submittedBy})
 * @param clientNumber        the resolved submitting client (null for a ministry user), §12.4
 * @param clientLocnCode      its location
 * @param adminDistrictNo     district org unit from {@code districtCode} ({@code RESULTS_ORG_UNIT_NO_GET})
 * @param userFilename        the uploaded file's name
 * @param submissionTimestamp when the upload was accepted ({@code g_date_processed} is the processing time)
 * @param userIsMinistry      {@code user_is_ministry_ind}: no client
 * @param validationOnly      {@code validationIndicator=true}: run everything, then roll each opening back
 */
public record XmlSubmissionContext(
    long submissionId,
    UserContext user,
    String submittedBy,
    String clientNumber,
    String clientLocnCode,
    Long adminDistrictNo,
    String userFilename,
    LocalDateTime submissionTimestamp,
    boolean userIsMinistry,
    boolean validationOnly) {
}
