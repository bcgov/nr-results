package ca.bc.gov.nrs.results.api.eventtracking;

/**
 * RESULTS610 / RESULTS615 type S header: Standards ID, Standards Name, Objective
 * ({@code STANDARDS_REGIME}). Name and objective are "" when the regime does not exist (legacy left
 * the OUT parameters unset).
 */
public record Evt610StandardsHeader(String standardsId, String standardsName, String objective) {
}
