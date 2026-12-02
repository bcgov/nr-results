package ca.bc.gov.nrs.results.api.opening.milestone.screen;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import java.util.List;

/** Request and response shapes of RESULTS325 Milestones and RESULTS326 Authorization Confirmation. */
public final class Ms325Views {

  private Ms325Views() {}

  /**
   * RESULTS325 after {@code RESULTS_325_MILESTONES.MAINLINE('GET')}.
   *
   * @param complianceDateInd    "Compliance Date Indicator": the category's compliance date rule id ("" when none)
   * @param saveAllowed          the edit area's Save / Cancel apart from "a row is selected"
   *                             ({@code getSaveDisabled}: not RET / AMG, {@code RESULTS325MILESTONESACTION/Save}
   *                             and the opening security)
   * @param declaredDateDisabled {@code getDeclaredDateCalendarDisabled}: the opening is RET
   * @param rows                 the grid, ordered by SU then PH, RG, FG, NR
   */
  public record Screen(
      long openingId,
      String complianceDateInd,
      boolean saveAllowed,
      boolean declaredDateDisabled,
      List<Row> rows) {}

  /**
   * One grid row ({@code RESULTS_325_MILESTONES.GET} cursor). An SU without milestones gives one row whose
   * milestone fields are "" and revision count null. Texts are "" for NULL.
   *
   * @param dueEarly          the "Due Early" cell: {@code due_early_date} (YYYY-MM) or else the early offset years
   * @param dueLate           the "Due Late" cell, likewise
   * @param declaredDate      YYYY-MM-DD
   * @param submissionDate    {@code declaration_submitted_date}, YYYY-MM-DD
   * @param commentInd        "Yes" / "No"
   * @param updateFcExistInd  'Y' when the opening has forest cover ({@code RESULTS_FOREST_COVER_EXIST_IND})
   * @param updateEnabled     {@code Results325ButtonManager.getUpdateIsEnabled}
   * @param undeclareEnabled  {@code Results325MilestonesForm.getUndeclareIsEnabled}
   * @param comments          the milestone's comments (legacy loaded them with the GET for the comment popup)
   */
  public record Row(
      long stockingStandardUnitId,
      String standardsUnitId,
      String netArea,
      String silvMilestoneType,
      String silvMilestone,
      String earlyOffsetYears,
      String lateOffsetYears,
      String dueEarlyDate,
      String dueLateDate,
      String dueEarly,
      String dueLate,
      String declaredDate,
      String declaredUserid,
      String submissionDate,
      String extentFeasibleDeclaredInd,
      String commentInd,
      String updateFcExistInd,
      Long revisionCount,
      boolean updateEnabled,
      boolean undeclareEnabled,
      List<Comment> comments) {}

  /**
   * One milestone comment (a tab of the comment popup; caption = the date, "New Comment" when unsaved).
   *
   * @param commentDate  YYYY-MM-DD
   * @param updateUserid "Comment entered by:"
   */
  public record Comment(long commentId, String commentDate, String commentText, String updateUserid,
      long revisionCount) {}

  /**
   * A new or changed comment saved with the milestone (legacy RESULTS_132_COMMENT_EDITOR SAVE: ADD without a
   * comment id, else CHANGE of it). Only changed comments are sent; a blank text is skipped, as legacy.
   */
  public record CommentInput(Long commentId, Long revisionCount, String commentText) {}

  /**
   * RESULTS325 Save of the edit area ({@code MAINLINE('SAVE_ITEM')}).
   *
   * @param openingRevisionCount      {@code useOpening().revisionCount} (stale check on the opening touch)
   * @param revisionCount             the milestone row's revision count
   * @param declaredDate              "Declared Date (YYYY-MM-DD)" as typed
   * @param extentFeasibleDeclaredInd DEP 'Y' / 'N' (FG); null keeps the row's value
   * @param authorized                the RESULTS326 confirmation was given for this opening in this session
   */
  public record DeclareRequest(
      TombstoneKeyCheck keyCheck,
      Long openingRevisionCount,
      long stockingStandardUnitId,
      String silvMilestoneType,
      Long revisionCount,
      String declaredDate,
      String extentFeasibleDeclaredInd,
      boolean authorized,
      List<CommentInput> comments) {}

  /** RESULTS325 Undeclare ({@code MAINLINE('undeclare')}) with the reason from the popup. */
  public record UndeclareRequest(
      TombstoneKeyCheck keyCheck,
      Long openingRevisionCount,
      long stockingStandardUnitId,
      String silvMilestoneType,
      Long revisionCount,
      String undeclareReason) {}

  /**
   * RESULTS326 "Authorized": legacy {@code AuthorizationToken} (opening id, licence number, user id), kept by the
   * client for the browser session; a declaration must then say {@code authorized: true}.
   */
  public record Authorization(String openingId, String licenceNumber, String userId) {}
}
