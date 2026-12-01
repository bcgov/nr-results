package ca.bc.gov.nrs.results.api.opening.landstatus;

import java.math.BigDecimal;

/**
 * The summed area of one (stocking status, stocking type) pair: either
 * {@code SUM(forest_cover.silv_polygon_net_area)} or
 * {@code SUM(forest_cover_non_mapped_area.non_mapped_area)} of an opening.
 * Each legacy land-status cursor only filters on status and type, so summing
 * per pair first and classifying the pairs in Java gives the same totals.
 *
 * @param statusCode stocking status code (may be null)
 * @param typeCode   stocking type code (may be null)
 * @param area       the sum; null when every summed value was null (Oracle {@code SUM})
 */
public record StockingAreaSum(String statusCode, String typeCode, BigDecimal area) {}
