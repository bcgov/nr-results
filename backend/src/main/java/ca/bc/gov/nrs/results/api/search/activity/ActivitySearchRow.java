package ca.bc.gov.nrs.results.api.search.activity;

/**
 * One RESULTS105 row: the GET cursor of RESULTS_105_ACTIVITY_SEARCH, in its
 * column order. Technique and method are the actual codes when
 * {@code resultsInd} is Y, otherwise the planned codes.
 *
 * @param openingDisp     legacy opening_disp ("grid+letter square quad.sub number")
 * @param projectId       built project id (base + fiscal year + org code + sequence), or null
 * @param completionDate  NVL(completion, planned) as YYYY-MM-DD
 * @param silvFundSrceCode NVL(actual, planned) funding source
 */
public record ActivitySearchRow(
    String openingDisp,
    String forestFileId,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId,
    Long activityTreatmentUnitId,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String fiaProjectId,
    String openCategoryCode,
    Long openingId,
    Long silvicultureProjectId,
    Long revisionCount,
    String projectId,
    String silvProjectStatusCode,
    String completionDate,
    String resultsInd,
    String distAdminZone,
    String silvFundSrceCode) {}
