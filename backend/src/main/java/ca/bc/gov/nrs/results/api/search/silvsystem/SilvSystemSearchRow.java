package ca.bc.gov.nrs.results.api.search.silvsystem;

/**
 * One SIL35 row (legacy Sil35SilvSysSrchBean). On Select, RESULTS316 copies
 * the system, variant and cut phase codes (Results316DisturbRsltsAction
 * processSystemSearchResults).
 */
public record SilvSystemSearchRow(
    String silvSystemCode, String silvSystemVariantCode, String silvCutPhaseCode, String description) {}
