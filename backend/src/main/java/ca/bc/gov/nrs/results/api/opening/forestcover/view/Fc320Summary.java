package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import java.util.List;

/**
 * RESULTS320 Forest Cover Summary: what {@code RESULTS_320_FOREST_COV_SUMM.MAINLINE('GET')}
 * returned plus the link enablement {@code Results320ForestCovSummForm} computed for the caller.
 *
 * @param lastActionDate    {@code p_last_action_date}: MAX(FOREST_COVER.UPDATE_TIMESTAMP) as YYYY-MM-DD ("" if none)
 * @param commentInd        {@code p_stocking_comment}: "Yes" / "No" (FORCOVER opening comments, and forest cover exists)
 * @param openingCategory   {@code P_OPENING_CATEGORY}: OPENING.OPEN_CATEGORY_CODE ("" if none)
 * @param disturbanceExists {@code P_DISTURBANCE_EXISTS_IND} = 'Y': the opening has a DN activity
 * @param deleteEnabled     {@code getFCDeleteEnabled}: rows, System Admin, status not AMG/AMD/DFT/SUB
 * @param newEnabled        {@code getFCNewEnabled}: opening loaded, status not AMG/AMD/DFT/SUB,
 *                          RESULTS321OPENFORESTCOVEDITACTION/Save + opening security, FT* needs a disturbance
 * @param historyEnabled    {@code getFCHistoryEnabled}: rows exist
 * @param rows              the grid, ordered by polygon, layer, SU (legacy {@code ORDER BY 5, 7, 4})
 */
public record Fc320Summary(
    String lastActionDate,
    String commentInd,
    String openingCategory,
    boolean disturbanceExists,
    boolean deleteEnabled,
    boolean newEnabled,
    boolean historyEnabled,
    List<Fc320Row> rows) {

  public Fc320Summary {
    rows = rows == null ? List.of() : List.copyOf(rows);
  }
}
