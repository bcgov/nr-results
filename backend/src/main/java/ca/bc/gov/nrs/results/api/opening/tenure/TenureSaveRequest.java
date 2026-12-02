package ca.bc.gov.nrs.results.api.opening.tenure;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS305 Save (legacy {@code saveBean}): with no {@code revisionCount} a
 * new tenure is added (ADD); with one, the row's prime licence indicator is
 * changed (CHANGE), as {@code RESULTS_305_MULTI_TENURE.SAVE} decided.
 *
 * @param keyCheck            tombstone key-changed payload ({@code useOpening().keyCheck()})
 * @param cutBlockOpenAdminId the edited row (CHANGE)
 * @param revisionCount       the edited row's revision count (CHANGE); null for ADD
 * @param forestFileId        Licence Number ({@code p_forest_file_id_c})
 * @param cuttingPermitId     Cutting Permit
 * @param cutBlockId          Cut Block
 * @param timberMark          Timber Mark
 * @param primeLicenceInd     Primary Licence radio: {@code "Yes"} / {@code "No"}
 */
public record TenureSaveRequest(
    TombstoneKeyCheck keyCheck,
    Long cutBlockOpenAdminId,
    Long revisionCount,
    String forestFileId,
    String cuttingPermitId,
    String cutBlockId,
    String timberMark,
    String primeLicenceInd) {}
