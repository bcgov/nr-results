package ca.bc.gov.nrs.results.api.opening.activity.list;

import java.util.List;

/**
 * RESULTS315 screen data ({@code RESULTS_315_ACTIVITIES.MAINLINE} GET / Sort OUT parameters).
 *
 * @param openingId               the opening
 * @param sortOrder               the order applied ({@link Act315Sort})
 * @param trialComment            {@code 'Yes'} when an SXTRIAL opening comment exists, else {@code 'No'}
 * @param maxDisturbanceStartDate MAX(DN start date)
 * @param maxDisturbanceEndDate   also MAX(DN <b>start</b> date): legacy bug kept (body 26-27)
 * @param disturbanceRecordCount  {@code RESULTS_DIST_RECORD_COUNT}
 * @param forestCoverExistsInd    {@code RESULTS_FOREST_COVER_EXIST_IND(opening, 'N')}
 * @param rows                    the grid
 */
public record Act315List(
    long openingId,
    Act315Sort sortOrder,
    String trialComment,
    String maxDisturbanceStartDate,
    String maxDisturbanceEndDate,
    long disturbanceRecordCount,
    String forestCoverExistsInd,
    List<Act315Row> rows) {}
