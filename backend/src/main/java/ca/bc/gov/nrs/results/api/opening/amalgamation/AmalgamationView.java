package ca.bc.gov.nrs.results.api.opening.amalgamation;

import java.util.List;

/**
 * RESULTS210 Amalgamation Submission View ({@code results210AmgApp.jsp}; docs/legacy/screens.md "RESULTS210"), read
 * by amalgamation id. Values are the legacy display strings ({@code YYYY-MM-DD} dates, {@code TO_CHAR} areas).
 *
 * @param amalgamationId     {@code OPENING_AMALGAMATION_ID}
 * @param newOpeningId       the new (AMG) opening the children merge into
 * @param submittedBy        "Submitted By": the new opening's {@code ENTRY_USERID}
 * @param submissionDate     "Submission Date": the new opening's {@code ENTRY_TIMESTAMP}
 * @param xmlSubmission      "XML Submission": {@code XML_SUBMISSION_IND} (Y = ESF)
 * @param orgUnitNo          district ({@code ORG_UNIT} of the new opening's {@code GEO_DISTRICT_NO})
 * @param orgUnitCode        district code
 * @param orgUnitName        district name
 * @param openingStatusCode  the new opening's status (AMG while the request is pending)
 * @param newOpening         "Amalgamation Opening" row
 * @param amalgamatedOpenings "Amalgamation List", primary first
 * @param preApproval        the existing pre-approval ({@code RESULTS_INBOX_PREVIEW}), or null
 * @param buttons            the legacy enable / visibility rules for the caller
 */
public record AmalgamationView(
    long amalgamationId,
    long newOpeningId,
    String submittedBy,
    String submissionDate,
    String xmlSubmission,
    Long orgUnitNo,
    String orgUnitCode,
    String orgUnitName,
    String openingStatusCode,
    OpeningRow newOpening,
    List<OpeningRow> amalgamatedOpenings,
    PreApproval preApproval,
    Buttons buttons) {

  public AmalgamationView {
    amalgamatedOpenings = amalgamatedOpenings == null ? List.of() : List.copyOf(amalgamatedOpenings);
  }

  /**
   * One opening row: gross area, actual disturbance start, and {@code GET_MILESTONE_INFORMATION} for PH / RG / FG.
   *
   * @param primaryInd "Primary Opening" Y/N (null on the new-opening row)
   */
  public record OpeningRow(long openingId, String grossArea, String actHarvStartDt, String phDeclaredDt,
      String rgDeclaredDt, String fgDeclaredDt, String primaryInd) {}

  /** The pre-approval shown to approvers (legacy inbox preview comment). */
  public record PreApproval(long resultsInboxPreviewId, String previewerUserid, String datePreviewed,
      String previewerComment) {}

  /**
   * Legacy {@code Results210AmgAppForm} rules for this caller.
   *
   * @param approveEnabled    {@code getApproveIsEnabled}: SYSTEM_ADMIN or {@code RESULTS210AMGAPPACTION/Approve}
   * @param notApproveEnabled {@code getNotApproveIsEnabled}: SYSTEM_ADMIN or {@code .../Not Approve}
   * @param preApproveVisible {@code getIsPreviewVisible}: not approve-enabled, a previewer, no pre-approval yet, and
   *                          the user's org unit is the district; Approve is hidden when this is true
   */
  public record Buttons(boolean approveEnabled, boolean notApproveEnabled, boolean preApproveVisible) {}
}
