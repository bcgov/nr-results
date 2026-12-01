package ca.bc.gov.nrs.results.api.projects;

/**
 * RESULTS520 / RESULTS525 defaults ({@code setDefaults}): the district-level user's org unit, status Planned.
 *
 * @param orgUnitNo         ORG_UNIT_NO or ""
 * @param projectStatusCode {@code PLN}
 */
public record Proj520Defaults(String orgUnitNo, String projectStatusCode) {}
