package ca.bc.gov.nrs.results.api.search.activity;

/**
 * RESULTS105 normal-mode defaults (fresh screen and Clear; legacy
 * {@code setDefaults()}). Select mode overrides activity status (U), results
 * indicator (P), org unit and base with the project's values.
 *
 * @param orgUnit      the user's org unit when it is a district (Results105FieldManager.getDefaultOrgUnit)
 * @param clientLocked the client number field is disabled (not a ministry user)
 */
public record ActivitySearchDefaults(
    String orgUnit,
    String clientNumber,
    String clientName,
    String activityStatusInd,
    String resultsInd,
    String sort,
    boolean clientLocked) {}
