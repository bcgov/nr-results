package ca.bc.gov.nrs.results.api.opening.tenure;

/**
 * One row of the RESULTS305 tenure list ({@code RESULTS_305_MULTI_TENURE.GET},
 * mapped by {@code Results305MultiTenureBeanJDBCAdaptor}). Texts are as the
 * legacy bean held them: trimmed, NULL as {@code ""} (so a stored
 * {@code ' '} cutting permit shows blank).
 *
 * @param cutBlockOpenAdminId    CUT_BLOCK_OPEN_ADMIN_ID
 * @param forestFileId           licence number
 * @param cuttingPermitId        cutting permit
 * @param cutBlockId             cut block
 * @param timberMark             timber mark
 * @param plannedGrossBlockArea  {@code TO_CHAR(planned_gross_block_area,'fm9999990.0999')}
 * @param plannedNetBlockArea    {@code TO_CHAR(planned_net_block_area,'fm9999990.0999')}
 * @param openingPrimeLicenceInd {@code DECODE(ind,'Y','Yes','N','No')} ({@code ""} otherwise)
 * @param openingId              CUT_BLOCK_OPEN_ADMIN.OPENING_ID
 * @param revisionCount          CUT_BLOCK_OPEN_ADMIN.REVISION_COUNT (send back on Save/Delete)
 * @param blkForestFileId        "Managed By" licence (PRMT_AUTHZD_BLK.FOREST_FILE_ID)
 * @param blkCutPermitId         "Managed By" cutting permit (PRMT_AUTHZD_BLK.CUTTING_PERMIT_ID)
 * @param blockStatusSt          FTA CUT_BLOCK.BLOCK_STATUS_ST ("Stat")
 */
public record TenureRow(
    long cutBlockOpenAdminId,
    String forestFileId,
    String cuttingPermitId,
    String cutBlockId,
    String timberMark,
    String plannedGrossBlockArea,
    String plannedNetBlockArea,
    String openingPrimeLicenceInd,
    String openingId,
    long revisionCount,
    String blkForestFileId,
    String blkCutPermitId,
    String blockStatusSt) {}
