package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * Outcome of a RESULTS201 row action or of Approve Selected. Legacy re-ran the search afterwards; the screen
 * does the same.
 *
 * @param messages the screen messages, in legacy order (success, e-mail warnings; for Approve Selected each
 *                 item's messages and errors in turn)
 * @param items    Approve Selected only: one entry per selected row
 */
public record Inbox201ActionResult(List<UiMessage> messages, List<ItemResult> items) {

  /** One Approve Selected item: approved (its own transaction committed) or not, with its messages. */
  public record ItemResult(Inbox201Item item, boolean approved, List<UiMessage> messages) {}

  public static Inbox201ActionResult of(List<UiMessage> messages) {
    return new Inbox201ActionResult(messages, List.of());
  }
}
