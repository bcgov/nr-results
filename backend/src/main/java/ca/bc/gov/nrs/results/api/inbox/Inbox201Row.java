package ca.bc.gov.nrs.results.api.inbox;

/**
 * One RESULTS201 result row: the {@code RESULTS201_INBOX_SEARCH_TEMP} cursor columns
 * (Results201InboxSrchBeanJDBCAdaptor; docs/legacy/plsql-catalog.md "RESULTS_201_INBOX_SRCH.GET") and the
 * per-row button flags ({@link Inbox201RowActions}).
 *
 * @param adminDistrictNo   ADMIN_DISTRICT_NO (text, as the temp table held it)
 * @param inboxType         Opening, Amalgamate, Amendment, Relief or Standards
 * @param clientDesc        client number and location (Standards: client number only)
 * @param openingId         OPEN_ID
 * @param amendmentNumber   OPENING_AMENDMENT_NUMBER (AMD/SUB openings)
 * @param reliefApplicationId SILV_RELIEF_APPLICATION_ID (Relief rows)
 * @param amalgamationId    OPENING_AMALGAMATION_ID
 * @param ripId             RIP_ID: the concatenated RESULTS_INBOX_PREVIEW ids ("" when not pre-approved)
 * @param previewCommentInd PREVIEW_COMMENT_IND (Yes / No)
 * @param licence           prime licence
 * @param cp                cutting permit
 * @param tm                timber mark
 * @param cb                cut block
 * @param status            opening, relief application or standards regime status
 * @param submit            submit date text (YYYY-MM-DD)
 * @param standardsId       STANDARDS_ID (regime of the first SU, or the Standards row's regime)
 * @param multiSsuInd       MULTI_SSU_IND (Y renders "(+)" and opens RESULTS206)
 * @param openingNumber     formatted opening number
 * @param submittedByUserid SUBMITTED_BY_USERID
 * @param opRevisionCount   OPENING.REVISION_COUNT when searched (Accept, Not Approve, Submit, Delete send it back)
 * @param actions           button visibility and enablement
 */
public record Inbox201Row(
    String adminDistrictNo,
    String inboxType,
    String clientDesc,
    Long openingId,
    Long amendmentNumber,
    Long reliefApplicationId,
    Long amalgamationId,
    String ripId,
    String previewCommentInd,
    String licence,
    String cp,
    String tm,
    String cb,
    String status,
    String submit,
    String standardsId,
    String multiSsuInd,
    String openingNumber,
    String submittedByUserid,
    Long opRevisionCount,
    Inbox201RowActions actions) {

  public static final String OPENING = "Opening";
  public static final String AMENDMENT = "Amendment";
  public static final String AMALGAMATE = "Amalgamate";
  public static final String RELIEF = "Relief";
  public static final String STANDARDS = "Standards";

  public Inbox201Row withActions(Inbox201RowActions a) {
    return new Inbox201Row(adminDistrictNo, inboxType, clientDesc, openingId, amendmentNumber,
        reliefApplicationId, amalgamationId, ripId, previewCommentInd, licence, cp, tm, cb, status, submit,
        standardsId, multiSsuInd, openingNumber, submittedByUserid, opRevisionCount, a);
  }
}
