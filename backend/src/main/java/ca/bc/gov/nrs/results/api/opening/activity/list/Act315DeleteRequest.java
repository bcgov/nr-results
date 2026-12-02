package ca.bc.gov.nrs.results.api.opening.activity.list;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS315 row Delete: legacy posted the row's {@code revision_count} ({@code handleRemove}).
 *
 * @param keyCheck      tombstone key-changed payload
 * @param revisionCount the listed row's ATU revision
 */
public record Act315DeleteRequest(TombstoneKeyCheck keyCheck, Long revisionCount) {}
