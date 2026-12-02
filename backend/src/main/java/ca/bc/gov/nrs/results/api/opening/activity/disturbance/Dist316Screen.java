package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

/**
 * RESULTS316 screen data: {@code RESULTS_316_DISTURB_RSLTS.MAINLINE} GET (and GET_DEFAULTS for a new disturbance)
 * OUT parameters (nr-mof-db {@code PACKAGE_BODIES/V9.00811__RESULTS_316_DISTURB_RSLTS.sql} 20-118, 650-680).
 * Texts as legacy showed them ('' for NULL; dates YYYY-MM-DD).
 *
 * @param activityTreatmentUnitId null for a new disturbance
 * @param silvBaseCode            DN (blank for a new one: SAVE uses {@code NVL(base, 'DN')})
 * @param silvBaseCodeDesc        {@code base||' - '||description}; "DN - Denudation" for a new one (legacy action)
 * @param silvTechniqueCode       not shown; posted back by the session form (server keeps the stored value)
 * @param resultsInd              not shown; the stored value (SAVE CHANGE writes it back)
 * @param commentsInd             Y when an ACTIVITY_TU_COMMENT_LINK row exists
 * @param mapImageInd             'Y' when the activity has geometry (legacy: rendered-image flag; Q12), default N
 * @param revisionCount           the ATU revision; null for a new one (Delete disabled)
 * @param openingRevisionCount    {@code results_opening.get_revision_count} (SAVE / REMOVE lock the opening on it)
 * @param notFoundWarning         legacy {@code results.web.warning.disturb.notfound}: an ATU id was given but the
 *                                code, area, start date and system are all blank ({@code Results316DisturbRsltsAction}
 *                                handleGet)
 */
public record Dist316Screen(
    Long activityTreatmentUnitId,
    String activityLicenseeId,
    String silvBaseCode,
    String silvBaseCodeDesc,
    String silvTechniqueCode,
    String silvSystemCode,
    String silvSystemVariantCode,
    String silvCutPhaseCode,
    String drForestFileId,
    String drCuttingPermitId,
    String drCutBlockId,
    String disturbanceStartDate,
    String atuCompletionDate,
    String treatmentAmount,
    String resultsInd,
    String disturbanceCode,
    String disturbanceCompletedInd,
    String commentsInd,
    String mapImageInd,
    Long revisionCount,
    Long openingRevisionCount,
    long disturbanceRecordCount,
    String forestCoverExistsInd,
    boolean notFoundWarning) {}
