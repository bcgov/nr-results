package ca.bc.gov.nrs.results.api.search.stdunit;

import java.math.BigDecimal;

/**
 * One RESULTS110 row: one per standards unit and stocking layer (outer join),
 * so an SU with several layers appears on several rows. Text values are
 * trimmed as the legacy bean setters trimmed them.
 *
 * @param standardsUnitId the SU label (STANDARDS_UNIT_ID), which legacy Details
 *                        passed to RESULTS310 as the bucket's {@code p_stocking_standard_unit_id}
 */
public record StandardsUnitSearchRow(
    String forestFileId,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId,
    String opening,
    String openingNumber,
    Long standardsRegimeId,
    String standardsUnitId,
    String stockingLayerCode,
    BigDecimal netArea,
    BigDecimal regenDelayOffsetYrs,
    BigDecimal freeGrowingEarlyOffsetYrs,
    BigDecimal freeGrowingLateOffsetYrs,
    BigDecimal targetStocking,
    BigDecimal minStockingStandard,
    String preferredSpecies,
    String openCategoryCode,
    Long openingId) {}
