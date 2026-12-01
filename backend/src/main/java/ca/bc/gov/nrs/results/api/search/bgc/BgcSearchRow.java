package ca.bc.gov.nrs.results.api.search.bgc;

/**
 * One SIL52 row (Sil52BgcSearchBean). On Select the caller receives all seven
 * BEC values; {@code siteSeriesDesc} is the Notes column.
 */
public record BgcSearchRow(
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeriesCd,
    String becSiteSeriesPhaseCd,
    String becSeral,
    String siteSeriesDesc) {}
