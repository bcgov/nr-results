package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;

/** Message keys of RESULTS210 (legacy ApplicationResources, plus the server-side checks added here). */
public final class AmalgamationErrors {

  private AmalgamationErrors() {}

  /** {@code results.web.warning.amalgamation.approval.success}. */
  public static final String APPROVAL_SUCCESS = "results.web.warning.amalgamation.approval.success";
  /** {@code results.web.warning.amalgamation.rejection.success}. */
  public static final String REJECTION_SUCCESS = "results.web.warning.amalgamation.rejection.success";
  /** {@code results.web.warning.save.success}. */
  public static final String SAVE_SUCCESS = "results.web.warning.save.success";
  /** {@code results.web.submittedBy.email.notfound}: "NOTE: Email address was not found for userid: {0}, ...". */
  public static final String EMAIL_NOT_FOUND = "results.web.submittedBy.email.notfound";
  /** {@code results.web.usr.database.record.already_preapproved}. */
  public static final String ALREADY_PREAPPROVED = "results.web.usr.database.record.already_preapproved";
  /** {@code results.web.error.usr.cannot.be.blank.reject}: "{0} field cannot be blank when rejecting." (new use). */
  public static final String REJECT_NOTE_REQUIRED = "results.web.error.usr.cannot.be.blank.reject";
  /** New: the reject note does not fit the 2000-character audit description. */
  public static final String REJECT_NOTE_LENGTH = "results.error.amalgamation.reject.note.length";
  /** {@code results.web.usr.database.unexpected}. */
  public static final String UNEXPECTED = "results.web.usr.database.unexpected";

  /** Legacy label of the reject reason popup ({@code getRejectReason.jsp} title). */
  public static final String REJECT_NOTE_LABEL = "Reject Reason";

  /** MAINLINE's WHEN OTHERS: {@code results.web.usr.database.unexpected:results_210_amalg_app,MAINLINE,code,text}. */
  public static RuleViolation unexpected(String sqlCode, String sqlErrm) {
    return RuleViolation.error(UNEXPECTED, "results_210_amalg_app", "MAINLINE", sqlCode, sqlErrm);
  }
}
