package ca.bc.gov.nrs.results.api.inbox.approval;

/**
 * The type-specific key of a {@code RESULTS_INBOX_PREVIEW} row (pre-approval), as the legacy callers passed it to
 * {@code RESULTS_INBOX_PREVIEW_PKG.MAINLINE}: exactly the fields of one inbox type are set.
 */
public record PreviewKey(Long openingId, Long openingAmendmentNumber, Long standardsRegimeId,
    Long silvReliefApplicationId, Long openingAmalgamationId) {

  public static PreviewKey amendment(long openingId, long amendmentNumber) {
    return new PreviewKey(openingId, amendmentNumber, null, null, null);
  }

  public static PreviewKey standards(long standardsRegimeId) {
    return new PreviewKey(null, null, standardsRegimeId, null, null);
  }

  public static PreviewKey relief(long reliefApplicationId) {
    return new PreviewKey(null, null, null, reliefApplicationId, null);
  }

  public static PreviewKey amalgamation(long amalgamationId) {
    return new PreviewKey(null, null, null, null, amalgamationId);
  }
}
