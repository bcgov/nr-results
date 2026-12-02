package ca.bc.gov.nrs.results.api.admin.districtoptions;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import java.util.List;

/**
 * RESULTS515 screen entry.
 *
 * @param defaultOrgUnitNo  legacy {@code setDefaults}: the user's own org unit (searched at once when present)
 * @param canSelectDistrict legacy {@code hasMultipleOrgUnits()}: System Admin (a user now acts for one org unit)
 * @param orgUnits          the District drop-down, {@code results.lookup.orgUnitFiltered} with the user's org unit
 */
public record Dist515Context(Long defaultOrgUnitNo, boolean canSelectDistrict, List<CodeEntry> orgUnits) {}
