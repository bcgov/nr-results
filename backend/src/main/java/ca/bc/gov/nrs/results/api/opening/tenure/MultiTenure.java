package ca.bc.gov.nrs.results.api.opening.tenure;

import java.util.List;

/**
 * The RESULTS305 screen data: the opening's tenures (legacy {@code dataBean.items},
 * ordered by licence, CP, block). The legacy screen paged them 4 at a time.
 *
 * @param openingId the opening
 * @param rows      the tenure rows (the blank no-tenure row is never listed)
 */
public record MultiTenure(long openingId, List<TenureRow> rows) {}
