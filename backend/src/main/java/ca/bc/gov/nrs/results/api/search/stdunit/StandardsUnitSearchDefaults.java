package ca.bc.gov.nrs.results.api.search.stdunit;

/**
 * Results110StdUnitSrchForm.setDefaults() for a fresh screen and for Clear:
 * every user gets their org unit and their client (with its name), sort by
 * opening. {@code clientLocked}: the JSP disabled the client number for
 * non-ministry users.
 */
public record StandardsUnitSearchDefaults(
    String orgUnitNo, String clientNumber, String clientName, String sortBy, boolean clientLocked) {}
