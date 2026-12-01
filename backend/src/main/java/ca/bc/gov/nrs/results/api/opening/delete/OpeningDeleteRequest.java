package ca.bc.gov.nrs.results.api.opening.delete;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * Body of {@code DELETE /api/v1/results/openings/{openingId}} (RESULTS301 Delete).
 *
 * @param keyCheck      legacy {@code performKeyChangedTest} payload ({@code useOpening().keyCheck()}).
 *                      Its {@code loaded} keys are also the tombstone values legacy put in the DEL
 *                      audit description (the form's {@code P_OPENING_NUMBER_1..4}, {@code P_CLIENT_*},
 *                      licence/CP/mark/block; admin district = {@code orgUnitNo}).
 * @param revisionCount {@code OPENING.REVISION_COUNT} as loaded (legacy {@code P_REVISION_COUNT}); checked
 *                      only by the final {@code DELETE FROM opening} (RESULTS_DELETE_OPENING step 31)
 */
public record OpeningDeleteRequest(TombstoneKeyCheck keyCheck, Long revisionCount) {}
