package ca.bc.gov.nrs.results.api.admin.treatmentregime;

/**
 * One regime activity as {@code RESULTS_531_TRMT_REG_ACT.get} listed it (V9.00840 body 84-111). Codes are
 * {@code ""} for NULL.
 *
 * @param estimatedUnitCost {@code TO_CHAR(xref.estimated_unit_cost,'FM$9,999,990.00')}, "" when NULL
 * @param plannedDate       {@code YYYY-MM-DD}, "" when there is no activation base date
 */
public record Trt531Activity(
    long treatmentRegimeActivityId,
    long treatmentRegimeId,
    Integer activityStartOffsetYears,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvObjectiveCode1,
    String silvObjectiveCode2,
    String silvObjectiveCode3,
    long revisionCount,
    String estimatedUnitCost,
    String plannedDate) {}
