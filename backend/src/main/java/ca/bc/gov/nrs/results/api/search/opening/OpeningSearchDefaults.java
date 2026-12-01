package ca.bc.gov.nrs.results.api.search.opening;

/**
 * SIL56 defaults (fresh render and Clear).
 *
 * @param clientLocked the client number field is read-only (licensee users)
 */
public record OpeningSearchDefaults(
    String orgUnitNo, String clientNumber, String clientName, String sortBy, boolean clientLocked) {}
