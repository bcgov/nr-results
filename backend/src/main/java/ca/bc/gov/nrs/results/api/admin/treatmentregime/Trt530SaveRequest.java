package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;

/**
 * RESULTS530 Save (legacy {@code RESULTS_530_TREATMENT_REGIME.SAVE}): no {@code treatmentRegimeId} inserts a regime
 * in {@code orgUnitNo}; with one, the regime loaded by Update is changed (its {@code revisionCount}).
 *
 * @param orgUnitNo for a new regime: the org unit of the list (legacy {@code regime.orgUnitNum}); ignored on update
 *                  (the stored org unit is kept, as the Update clone carried it)
 */
public record Trt530SaveRequest(
    Long treatmentRegimeId,
    Long revisionCount,
    Long orgUnitNo,
    String treatmentRegimeName,
    BecFields bec) {}
