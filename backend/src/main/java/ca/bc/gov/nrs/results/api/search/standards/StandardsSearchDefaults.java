package ca.bc.gov.nrs.results.api.search.standards;

/**
 * RESULTS501 setDefaultValues() (Results501StdsSrchForm.java:307-332), used on
 * a fresh screen and on Clear: a non-ministry user gets their client and its
 * name, a ministry user their org unit. The client field is never locked.
 */
public record StandardsSearchDefaults(String orgUnitNo, String clientNumber, String clientName) {}
