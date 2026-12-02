package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS316 Delete.
 *
 * @param keyCheck             tombstone key-changed payload
 * @param revisionCount        the ATU revision as loaded
 * @param openingRevisionCount the opening revision as loaded ({@code UPDATE_AUDIT_INFO} lock)
 */
public record Dist316DeleteRequest(TombstoneKeyCheck keyCheck, Long revisionCount, Long openingRevisionCount) {}
