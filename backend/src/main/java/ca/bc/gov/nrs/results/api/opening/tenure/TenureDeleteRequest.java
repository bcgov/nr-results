package ca.bc.gov.nrs.results.api.opening.tenure;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS305 row Delete: the row's values as listed (legacy posted the row's
 * hidden fields, display values, into {@code saveBean}).
 *
 * @param keyCheck        tombstone key-changed payload
 * @param revisionCount   the row's revision count
 * @param forestFileId    the row's licence (decides physical vs logical delete of the last tenure)
 * @param cuttingPermitId the row's cutting permit (unused by legacy REMOVE)
 * @param cutBlockId      the row's cut block (decides physical vs logical delete of the last tenure)
 * @param timberMark      the row's timber mark (unused by legacy REMOVE)
 * @param primeLicenceInd the row's Primary Licence text: {@code "Yes"}, {@code "No"} or blank
 */
public record TenureDeleteRequest(
    TombstoneKeyCheck keyCheck,
    Long revisionCount,
    String forestFileId,
    String cuttingPermitId,
    String cutBlockId,
    String timberMark,
    String primeLicenceInd) {}
