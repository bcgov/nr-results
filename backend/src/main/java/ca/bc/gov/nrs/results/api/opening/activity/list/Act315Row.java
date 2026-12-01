package ca.bc.gov.nrs.results.api.opening.activity.list;

/**
 * One RESULTS315 grid row: the {@code RESULTS_315_ACTIVITIES.get} cursor columns (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00810__RESULTS_315_ACTIVITIES.sql} 62-98), as the legacy JDBC adaptor read them
 * (texts; '' for NULL). Planned/actual columns follow {@code DECODE(results_ind, 'Y', actual, planned)}, so a
 * NULL {@code RESULTS_IND} shows the planned values.
 *
 * @param resultsInd              Rslt: Y completed, N planned (other values: never hidden by the status filter)
 * @param activityTreatmentUnitId ATU ID
 * @param silvBaseCode            Base
 * @param silvTechniqueCode       Tech: DN shows {@code DISTURBANCE_CODE}
 * @param silvMethodCode          Method: DN shows {@code SILV_SYSTEM_CODE}
 * @param silvObjective           objectives 1-3 joined with two spaces (legacy {@code ||'  '||})
 * @param atuStartDate            Start Date (YYYY-MM-DD)
 * @param completionDate          Completion Date: actual completion, or the planned date
 * @param plannedDate             the planned date (sort key only; not a legacy column)
 * @param treatmentAmount         Area
 * @param silvFundSrceCode        Fund
 * @param projectId               {@code build_project_id(base, fiscal year, org unit code, sequence)}
 * @param cmt                     {@code RESULTS_GET_COMMENT(atu, NULL)}: Y / N
 * @param map                     'Y' when the activity has geometry (legacy: rendered-image flag; Q12)
 * @param revisionCount           the ATU revision (row Delete)
 */
public record Act315Row(
    String resultsInd,
    long activityTreatmentUnitId,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvObjective,
    String atuStartDate,
    String completionDate,
    String plannedDate,
    String treatmentAmount,
    String silvFundSrceCode,
    String projectId,
    String cmt,
    String map,
    long revisionCount) {}
