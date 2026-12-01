package ca.bc.gov.nrs.results.api.opening.forestcover.view;

/**
 * One row of the RESULTS320 grid ({@code RESULTS_320_FOREST_COV_SUMM.GET} cursor, bean
 * {@code Results320ForestCovSummBean}): a forest cover layer row, or a non-mapped area row. Texts
 * as legacy displayed them ({@code ""} for NULL; numbers as {@code ResultSet.getString}).
 *
 * @param forestCoverId             FOREST_COVER_ID (the row Details positions RESULTS321 on it)
 * @param forestCoverLayerId        FOREST_COVER_LAYER_ID ("" on non-mapped rows)
 * @param standardsUnitId           SU column: STOCKING_STANDARD_UNIT.STANDARDS_UNIT_ID (legacy alias
 *                                  {@code stocking_standard_unit_id})
 * @param silvPolygonNo             Polygon ID
 * @param nonMappedAreaId           Non-Mapped Area ("" on layer rows)
 * @param layerNo                   Layer (FOREST_COVER_LAYER_CODE)
 * @param silvPolygonArea           Gross (the NMA area on non-mapped rows)
 * @param silvPolygonNetArea        Net
 * @param stockingStatus            Stat (code)
 * @param stockingType              Type (code)
 * @param referenceYear             Reference Year
 * @param treeSpecies1              Species Code 1 (SPECIES_ORDER 1 of the layer)
 * @param treeSpecies2              Species Code 2
 * @param treeSpecies3              Species Code 3
 * @param totalStemsPerHa           Stems/ha Total ("" for silviculture layers, CR731)
 * @param totalWellSpacedStemsPerHa Total Well Spaced
 * @param wellSpacedStemsPerHa      Well Spaced
 * @param freeGrowingStemsPerHa     Free Growing
 */
public record Fc320Row(
    long forestCoverId,
    String forestCoverLayerId,
    String standardsUnitId,
    String silvPolygonNo,
    String nonMappedAreaId,
    String layerNo,
    String silvPolygonArea,
    String silvPolygonNetArea,
    String stockingStatus,
    String stockingType,
    String referenceYear,
    String treeSpecies1,
    String treeSpecies2,
    String treeSpecies3,
    String totalStemsPerHa,
    String totalWellSpacedStemsPerHa,
    String wellSpacedStemsPerHa,
    String freeGrowingStemsPerHa) {}
