package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS320 "Delete Forest Cover" body (same shape as the 315 row Delete).
 *
 * @param keyCheck      tombstone key-changed payload ({@code useOpening().keyCheck()})
 * @param revisionCount the opening's {@code REVISION_COUNT} as the page loaded it (stale-page guard; the opening row
 *                      is not updated, as legacy did not); null skips the check
 */
public record ForestCoverDeleteRequest(TombstoneKeyCheck keyCheck, Long revisionCount) {}
