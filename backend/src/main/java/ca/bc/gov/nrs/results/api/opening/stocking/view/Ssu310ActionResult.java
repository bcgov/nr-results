package ca.bc.gov.nrs.results.api.opening.stocking.view;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * Outcome of a RESULTS310 write button.
 *
 * @param written  true when the button changed data (an amendment was created / submitted)
 * @param messages legacy confirmations to show ("Save successful.")
 */
public record Ssu310ActionResult(boolean written, List<UiMessage> messages) {

  public Ssu310ActionResult {
    messages = messages == null ? List.of() : List.copyOf(messages);
  }
}
