package ca.bc.gov.nrs.results.api.eventtracking;

/**
 * RESULTS610 / RESULTS615 type O header (docs/legacy/screens.md "E610", "E615"): the opening's prime
 * licence and its client, from the first client tier that has rows (cut block client R, then O, then
 * forest file client A). Every value is "" when absent, as the legacy OUT parameters showed.
 */
public record Evt610OpeningHeader(
    String openingId,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId,
    String forestFileId,
    String clientNumber,
    String location,
    String clientName) {

  static Evt610OpeningHeader empty(long openingId) {
    return new Evt610OpeningHeader(Long.toString(openingId), "", "", "", "", "", "", "");
  }
}
