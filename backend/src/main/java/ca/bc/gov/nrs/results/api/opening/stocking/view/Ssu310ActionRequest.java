package ca.bc.gov.nrs.results.api.opening.stocking.view;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * Body of the RESULTS310 Amendment and Submit Amendment buttons.
 *
 * @param keyCheck             tombstone key-changed payload ({@code useOpening().keyCheck()})
 * @param openingRevisionCount {@code p_revision_count_op} as loaded by the 310 GET (Submit Amendment
 *                             updates OPENING with it; ignored by Amendment, whose OPENING update had
 *                             no revision check)
 */
public record Ssu310ActionRequest(TombstoneKeyCheck keyCheck, Long openingRevisionCount) {}
