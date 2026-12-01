package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/** RESULTS301 Retire ({@code MAINLINE('CHANGE_STATUS')}): the key-changed payload and the loaded OPENING revision. */
public record RetireRequest(TombstoneKeyCheck keyCheck, Long revisionCount) {}
