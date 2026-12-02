package ca.bc.gov.nrs.results.api.admin.activitycodes;

import java.util.List;

/**
 * RESULTS510 list for the Go criteria.
 *
 * @param silvBaseCode      criteria Base
 * @param silvTechniqueCode criteria Technique ("" = every technique of the base)
 * @param rows              ORDER BY base, technique NULLS FIRST, method NULLS FIRST (legacy)
 */
public record Act510List(String silvBaseCode, String silvTechniqueCode, List<Act510Xref> rows) {}
