package ca.bc.gov.nrs.results.api.xml.pipeline;

/**
 * Opening, tenure and amalgamation (docs/legacy/esf-submissions.md §5, §7 D.1-D.6, §9 C.3, C.4 (opening, CBOA),
 * C.4b, C.8 derive_opening_geometry, C.9, C.2 steps 6 (CBOA loop, update_opening_milestones), 3 and 4).
 * Implemented in phase 9 (OPENING agent). All methods run in the orchestrator's per-opening savepoint and add
 * messages to the work instead of throwing (legacy never raised to its caller); a RuntimeException is a recoverable
 * infrastructure error (whole file retried in legacy).
 */
public interface XmlOpeningArea {

  /** {@code VALID_OPENING}: resolve or generate the opening id; set the shared fields it determines. */
  void resolve(XmlOpeningWork w);

  /** {@code ACCUMULATE_OPENING} then {@code ACCUMULATE_TENURE} (each) — before standards accumulation. */
  void accumulateOpeningAndTenure(XmlOpeningWork w);

  /** {@code ACCUMULATE_AMALG} (each candidate) — after standards accumulation; then mapsheet ({@code SET_MAPSHEET_INFO}). */
  void accumulateAmalgamationAndMapsheet(XmlOpeningWork w);

  /** {@code RESULTS_OPENING_VALIDATION.OPENING_VALIDATION}: D.1-D.6; it calls {@link XmlStandardsArea#validate} for D.7/D.8 at the legacy point. */
  void validate(XmlOpeningWork w);

  /** C.3 process_user_data (once per submission id) + C.4 process_opening incl. tenure/CBOA; calls {@link XmlStandardsArea#processStandards} where C.4 does. */
  void processOpening(XmlOpeningWork w);

  /** C.8 derive_opening_geometry. */
  void deriveOpeningGeometry(XmlOpeningWork w);

  /** C.2 step 6: CBOA mainline loop, then {@code update_opening_milestones(opening, user, 'Y')}. */
  void processCutBlocksAndMilestoneDates(XmlOpeningWork w);

  /** C.2 step 7: process_amalg (skipped by the orchestrator when earlier steps left messages). */
  void processAmalgamation(XmlOpeningWork w);

  /** C.2 steps 3-4: opening touch, then the empty-submission check (error 316, fixed for validation-only: T1). */
  void finish(XmlOpeningWork w);
}
