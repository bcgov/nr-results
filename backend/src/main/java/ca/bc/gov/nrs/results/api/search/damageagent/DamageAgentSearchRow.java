package ca.bc.gov.nrs.results.api.search.damageagent;

/**
 * One RESULTS125 row (legacy Results125DamageAgentSrchBean). The screen shows
 * only {@code description}, which is "CODE - description".
 */
public record DamageAgentSearchRow(String silvDamageAgentCode, String description) {}
