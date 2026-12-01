package ca.bc.gov.nrs.results.api.search.objective;

/**
 * One RESULTS120 row (legacy Results120ObjectiveSearchBean); {@code description}
 * is "base description / objective description".
 */
public record ObjectiveSearchRow(String silvBaseCode, String silvObjectiveCode, String description) {}
