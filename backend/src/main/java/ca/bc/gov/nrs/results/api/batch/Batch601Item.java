package ca.bc.gov.nrs.results.api.batch;

import java.util.List;

/**
 * One row of a {@code RESULTS_601_BATCH_SCRIPT} cursor, as legacy {@code batch/data/Results601BatchScript*List}
 * read it (every column as a string). Only the columns {@code EmailByDistrict} used are kept: element 6
 * {@code REGION_NAME} was never read, and {@code REGION_EMAIL_ADDRESS} (element 8) is resolved per district
 * through {@code MailRecipients.regionEmail} ({@code GET_REGION_EMAIL(ou.ORG_UNIT_NO)}).
 *
 * @param type          which cursor
 * @param id            element 0: opening / SSU / relief application / regime id
 * @param submittedDate element 1: {@code YYYY-MM-DD}
 * @param submitterName element 2: legacy {@code GET_CLIENT_NAME} (prime licensee) or, for regimes,
 *                      {@code SIL_GET_CLIENT_NAME(SUBMITTED_BY_USERID)}; null when not found
 * @param daysOverdue   element 3: {@code TRUNC(SYSDATE - submitted_date)} ({@code DUMMY} = "1" for cursor 5)
 * @param orgUnitNo     element 4: the grouping key
 * @param districtName  element 5: {@code ORG_UNIT.ORG_UNIT_NAME}
 * @param districtEmail element 7: {@code RESULTS_DISTRICT_PROFILE.INBOX_NOTIFIER_EMAIL_ADDRESS} (may be null)
 * @param auditEventIds cursor 5 only: the {@code SUB} audit events behind the row, marked
 *                      {@code EMAIL_SENT_IND='Y'} once the district e-mail went out
 */
public record Batch601Item(Batch601ItemType type, String id, String submittedDate, String submitterName,
    String daysOverdue, String orgUnitNo, String districtName, String districtEmail, List<Long> auditEventIds) {

  public Batch601Item {
    auditEventIds = auditEventIds == null ? List.of() : List.copyOf(auditEventIds);
  }
}
