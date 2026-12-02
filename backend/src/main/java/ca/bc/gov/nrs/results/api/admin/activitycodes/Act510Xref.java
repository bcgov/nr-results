package ca.bc.gov.nrs.results.api.admin.activitycodes;

/**
 * One SILV_ACTIVITY_XREF row as {@code RESULTS_510_ACTIVITY_MAINT.get} returned it (docs/legacy/screens.md AD510).
 *
 * @param silvActivityXrefId       the key
 * @param silvBaseCode             base
 * @param silvTechniqueCode        technique ("" when none)
 * @param silvMethodCode           method ("" when none)
 * @param silvActivityMeasureCode  UOM ({@code silv_activity_measurement_code})
 * @param estimatedUnitCost        the unit cost as Oracle's default NUMBER-to-text conversion showed it (e.g. "1.5")
 * @param description              "base desc / technique desc / method desc"
 * @param revisionCount            for the optimistic lock on Save
 */
public record Act510Xref(
    long silvActivityXrefId,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvActivityMeasureCode,
    String estimatedUnitCost,
    String description,
    long revisionCount) {}
