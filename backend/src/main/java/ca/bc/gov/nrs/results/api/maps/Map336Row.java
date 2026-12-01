package ca.bc.gov.nrs.results.api.maps;

/**
 * One RESULTS336 polygon table row (the RESULTS336_MAP_TEMP output cursor of
 * {@code RESULTS_336_FC_HIST_MAP.GET}). Numbers as {@code TO_CHAR}; "" where the break logic
 * blanked the column or the value is NULL.
 *
 * @param standardsUnitId          SU
 * @param silvPolygonNo            Poly #
 * @param silvPolygonArea          Poly Area
 * @param referenceYear            Ref Yr.
 * @param siteIndex                Site Indx
 * @param stockingStatusCode       Stck. Stats
 * @param stockingTypeCode         Stk. Type
 * @param forestCoverId            the polygon's FOREST_COVER_ID (map highlight key; not a legacy column)
 * @param forestCoverLayerCode     Lyr
 * @param totalStemsPerHa          Dens
 * @param totalWellSpacedStemsPerHa TWS
 * @param wellSpacedStemsPerHa     WS
 * @param freeGrowingStemsPerHa    FG
 * @param treeSpeciesCode          Spcs
 * @param avgAge                   Avg Age
 * @param avgHeight                Avg Ht
 * @param treeSpeciesPct           Spc %
 */
public record Map336Row(
    String standardsUnitId,
    String silvPolygonNo,
    String silvPolygonArea,
    String referenceYear,
    String siteIndex,
    String stockingStatusCode,
    String stockingTypeCode,
    String forestCoverId,
    String forestCoverLayerCode,
    String totalStemsPerHa,
    String totalWellSpacedStemsPerHa,
    String wellSpacedStemsPerHa,
    String freeGrowingStemsPerHa,
    String treeSpeciesCode,
    String avgAge,
    String avgHeight,
    String treeSpeciesPct) {}
