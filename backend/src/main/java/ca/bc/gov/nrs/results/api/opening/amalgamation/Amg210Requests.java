package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/** Request and response bodies of the RESULTS210 buttons. */
public final class Amg210Requests {

  private Amg210Requests() {}

  /** Not Approve: the legacy {@code getRejectReason.jsp} text (required). */
  public record RejectRequest(String rejectNote) {}

  /** Pre-Approve: the legacy {@code confirmPreApprove.jsp} comment (optional). */
  public record PreApproveRequest(String comment) {}

  /** Approve / Not Approve outcome: the legacy confirmations, in order. */
  public record DecisionResult(List<UiMessage> messages) {

    public DecisionResult {
      messages = messages == null ? List.of() : List.copyOf(messages);
    }
  }
}
