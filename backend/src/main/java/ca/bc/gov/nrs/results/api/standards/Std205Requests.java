package ca.bc.gov.nrs.results.api.standards;

import java.util.List;

/** RESULTS205 request and response bodies. */
public final class Std205Requests {

  private Std205Requests() {}

  /**
   * Approve / Not Approve: the screen's (editable) dates and reject note, and the regime revision it showed.
   *
   * @param revisionCount STANDARDS_REGIME.REVISION_COUNT as read (legacy passed the form's value to the procedure)
   */
  public record Decision(String effectiveDate, String expiryDate, String rejectNote, Long revisionCount) {
  }

  /** Pre-Approve: the previewer's comment (legacy confirmPreApprove.jsp "Comment"). */
  public record PreApprove(String previewerComment) {
  }

  /**
   * The outcome: the legacy confirmation texts ("Save successful.", e-mail notes) and the screen re-read after the
   * write (legacy handleGet), for staying on the page.
   */
  public record Result(List<String> messages, Std205Screen screen) {

    public Result {
      messages = messages == null ? List.of() : List.copyOf(messages);
    }
  }
}
