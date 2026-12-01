package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;

/**
 * RESULTS205 Standards Proposal as opened from the inbox (callingScreen /results201InboxSrchAction;
 * docs/legacy/screens.md "RESULTS205 Standards Proposal").
 *
 * @param regime     the read-only regime view (with the selected layer tab)
 * @param buttons    the legacy button state, computed server-side
 * @param preApproval the existing pre-approval (RESULTS_INBOX_PREVIEW), null when none
 */
public record Std205Screen(StandardsRegimeView regime, Buttons buttons, InboxPreApproval.Preview preApproval) {

  /**
   * @param approveVisible     {@code isApproveVisible}
   * @param approveEnabled     {@code getApproveEnabled}
   * @param preApproveVisible  {@code isPreviewVisible}
   * @param notApproveEnabled  {@code getRejectEnabled}
   * @param datesEditable      Effective / Expiry are inputs (from the inbox, status SUB)
   * @param rejectNoteEditable Reject Note is a textarea (always from the inbox)
   */
  public record Buttons(boolean approveVisible, boolean approveEnabled, boolean preApproveVisible,
      boolean notApproveEnabled, boolean datesEditable, boolean rejectNoteEditable) {
  }
}
