package ca.bc.gov.nrs.results.api.audit;

/**
 * Arguments of legacy {@code RESULTS_AUDIT.INSERT_AUDIT_EVENT}. Use the
 * factory methods and withers; unset values are NULL as in legacy.
 */
public record AuditEventRequest(
    Long openingId,
    Long standardsRegimeId,
    Long silvicultureProjectId,
    String actionCode,
    String description,
    String emailSentInd,
    String userId,
    Long xmlSubmissionId,
    Integer amendmentNumber,
    String openingStatus,
    String regimeStatus,
    boolean forceEventCreate,
    String updateUserId) {

  public static AuditEventRequest forOpening(long openingId, String actionCode, String description, String updateUserId) {
    return new AuditEventRequest(openingId, null, null, actionCode, description, "N", null, null, null,
        null, null, false, updateUserId);
  }

  public static AuditEventRequest forRegime(long regimeId, String actionCode, String description, String updateUserId) {
    return new AuditEventRequest(null, regimeId, null, actionCode, description, "N", null, null, null,
        null, null, false, updateUserId);
  }

  public static AuditEventRequest forProject(long projectId, String actionCode, String description, String updateUserId) {
    return new AuditEventRequest(null, null, projectId, actionCode, description, "N", null, null, null,
        null, null, false, updateUserId);
  }

  public AuditEventRequest withOpeningStatus(String s) {
    return new AuditEventRequest(openingId, standardsRegimeId, silvicultureProjectId, actionCode, description,
        emailSentInd, userId, xmlSubmissionId, amendmentNumber, s, regimeStatus, forceEventCreate, updateUserId);
  }

  public AuditEventRequest withRegime(Long regimeId, String status) {
    return new AuditEventRequest(openingId, regimeId, silvicultureProjectId, actionCode, description,
        emailSentInd, userId, xmlSubmissionId, amendmentNumber, openingStatus, status, forceEventCreate, updateUserId);
  }

  public AuditEventRequest withAmendmentNumber(Integer n) {
    return new AuditEventRequest(openingId, standardsRegimeId, silvicultureProjectId, actionCode, description,
        emailSentInd, userId, xmlSubmissionId, n, openingStatus, regimeStatus, forceEventCreate, updateUserId);
  }

  public AuditEventRequest withXmlSubmission(Long id, String emailSentInd) {
    return new AuditEventRequest(openingId, standardsRegimeId, silvicultureProjectId, actionCode, description,
        emailSentInd, userId, id, amendmentNumber, openingStatus, regimeStatus, forceEventCreate, updateUserId);
  }

  public AuditEventRequest forced() {
    return new AuditEventRequest(openingId, standardsRegimeId, silvicultureProjectId, actionCode, description,
        emailSentInd, userId, xmlSubmissionId, amendmentNumber, openingStatus, regimeStatus, true, updateUserId);
  }
}
