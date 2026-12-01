package ca.bc.gov.nrs.results.api.opening.stocking.history;

/**
 * One RESULTS313 Stocking Standards History row ({@code RESULTS_313_STOCKING_STD_HIS.GET_LIST},
 * nr-mof-db {@code PACKAGE_BODIES/V9.00808}). Texts as legacy showed them ({@code ""} for NULL).
 *
 * @param stockingEventHistoryId STOCKING_EVENT_HISTORY id (the Details target, RESULTS314)
 * @param amendmentNumber        "Amend #"
 * @param amendEventTimestamp    "Event Date/Time": NVL(OAH.submitted_date, SEH.amend_event_timestamp)
 *                               as {@code YYYY-MM-DD HH:MI AM}
 * @param actionDescription      "Action": RESULTS_AUDIT_ACTION_CODE.description
 * @param suCount                "# SUs": archived SUs of the event
 * @param totalNar               "Total NAR": SUM(net_area) of the archived SUs ("" with none)
 * @param esfSubmissionId        "ESF Submission Id"
 * @param submittedBy            "User Id - Submitted By": NVL(OAH.submitted_by_userid, SEH.entry_userid)
 * @param approvedBy             "User Id - Approved By": OAH.app_ent_by_userid
 * @param approveDate            "Approved Date" (YYYY-MM-DD)
 */
public record StdsHistory313Row(
    long stockingEventHistoryId,
    String amendmentNumber,
    String amendEventTimestamp,
    String actionDescription,
    String suCount,
    String totalNar,
    String esfSubmissionId,
    String submittedBy,
    String approvedBy,
    String approveDate) {}
