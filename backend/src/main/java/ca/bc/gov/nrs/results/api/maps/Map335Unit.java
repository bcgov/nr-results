package ca.bc.gov.nrs.results.api.maps;

/**
 * One RESULTS335 standards-unit table row ({@code Results335SpmapBean} items).
 *
 * @param standardsUnitId Standard Unit
 * @param netArea         Net Area ("" for NULL)
 * @param bgcZoneCode     BGC Zone
 */
public record Map335Unit(String standardsUnitId, String netArea, String bgcZoneCode) {}
