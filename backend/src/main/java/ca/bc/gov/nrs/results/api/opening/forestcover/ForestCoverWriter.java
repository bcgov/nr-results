package ca.bc.gov.nrs.results.api.opening.forestcover;

/**
 * The forest cover save: {@code ForestCoverStore.write} without the temp tables. Implemented by the forest cover
 * core (phase 6); used by RESULTS328 and, in phase 9, by the XML upload.
 */
public interface ForestCoverWriter {

  /**
   * Validates the draft with the {@code RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION} rules and, when
   * there are none, applies it as {@code RESULTS_PROCESS_XML.PROCESS_FOREST_COVER} did (archive, delete, insert,
   * spatial carry-over, land status). Runs inside the caller's transaction, after the caller's opening write
   * template steps (docs/opening-writes.md).
   *
   * @throws ca.bc.gov.nrs.results.api.exception.BusinessRuleException with every validation message, in legacy
   *         order, when the draft is rejected (nothing written)
   */
  ForestCoverSaveResult save(ForestCoverDraft draft, String userId);
}
