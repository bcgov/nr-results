package ca.bc.gov.nrs.results.api.admin.activitycodes;

/**
 * RESULTS510 Save (legacy {@code saveBean}) plus the Go criteria the list is re-read with afterwards.
 *
 * @param silvActivityXrefId      null = add (legacy {@code getSaveEnable}: blank xref id), else change
 * @param revisionCount           the loaded revision (change only)
 * @param silvBaseCode            Base (add; ignored on change, the selects were disabled)
 * @param silvTechniqueCode       Technique (add)
 * @param silvMethodCode          Method (add)
 * @param silvActivityMeasureCode UOM (add)
 * @param estimatedUnitCost       Unit Cost as typed
 * @param searchBaseCode          criteria Base, for the list returned after the save
 * @param searchTechniqueCode     criteria Technique
 */
public record Act510SaveRequest(
    Long silvActivityXrefId,
    Long revisionCount,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvActivityMeasureCode,
    String estimatedUnitCost,
    String searchBaseCode,
    String searchTechniqueCode) {}
