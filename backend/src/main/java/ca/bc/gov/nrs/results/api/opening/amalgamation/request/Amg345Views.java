package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * RESULTS345 Opening Amalgamation request shapes ({@code Results345OpenAmalgBean}; docs/legacy/screens.md "RESULTS345
 * Opening Amalgamation (submission)"). Legacy kept the primary and the list in the session form; here the browser holds
 * them and sends the ids, and every request re-reads the openings.
 */
public final class Amg345Views {

  private Amg345Views() {}

  /**
   * One opening as {@code RESULTS_345_OPEN_AMALG.get} returned it: its admin district ({@code p_org_unit_no}, for the
   * district check) and status, the prime tenure's gross area and disturbance start, and the PH / RG / FG milestone
   * texts ({@code get_milestone_information}).
   */
  public record Opening(long openingId, Long orgUnitNo, String openingStatusCode, String grossArea,
      String actHarvStartDt, String phDeclaredDt, String rgDeclaredDt, String fgDeclaredDt) {}

  /**
   * Go: the tombstone and the opening. {@code messages} carries legacy's confirmation "Only Openings with a status of
   * APP can be selected for amalgamation." when the status is not APP (Select as Primary / Add are then disabled).
   */
  public record Candidate(Tombstone tombstone, Opening opening, List<UiMessage> messages) {}

  /** Select as Primary / Add to Amalgamation List: the opening shown, and the current primary and list. */
  public record SelectionRequest(Long openingId, Long primaryOpeningId, List<Long> openingIds) {}

  /** Submit Amalgamation: the primary and the list (legacy {@code p_opening_ids_list}, primary first). */
  public record SubmitRequest(Long primaryOpeningId, List<Long> openingIds) {}

  /**
   * After Submit: the new AMG opening and its amalgamation (RESULTS210 shows it from the inbox), and the messages in
   * legacy order (e-mail warnings, "Save successful.", "Amalgamation submission succeeded. ...").
   */
  public record SubmitResult(long newOpeningId, long amalgamationId, List<UiMessage> messages) {}
}
