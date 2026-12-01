package ca.bc.gov.nrs.results.api.opening.comment;

import java.util.List;

/** Response shapes of the comment screens (RESULTS130, 131, 132). */
public final class CommentViews {

  private CommentViews() {}

  /**
   * One row of RESULTS130: a comment type of source OPEN and whether the
   * opening has comments of it.
   *
   * @param type        SILV_COMMENT_TYPE_CODE
   * @param description its description
   * @param commentInd  {@code Yes} or {@code No} (the legacy link text)
   */
  public record TypeIndicator(String type, String description, String commentInd) {}

  /** RESULTS130 Comment Summary. Types with comments come first, as legacy's UNION ALL. */
  public record Summary(CommentHeader header, List<TypeIndicator> types) {}

  /**
   * One RESULTS131 row.
   *
   * @param commentId   SILVICULTURE_COMMENT_ID
   * @param type        SILV_COMMENT_TYPE_CODE
   * @param commentDate {@code TO_CHAR(comment_date, 'YYYY-MM-DD')}
   * @param commentText COMMENT_TEXT
   */
  public record Row(long commentId, String type, String commentDate, String commentText) {}

  /**
   * RESULTS131 Comment List.
   *
   * @param statusLocked legacy getSaveAllowed status part: the header status is the
   *                     Retired or Amalgamate description (Add New disabled)
   */
  public record ListView(CommentHeader header, String source, String type, boolean statusLocked, List<Row> rows) {}

  /**
   * RESULTS132 Comment Editor. A blank editor (Add New) has no comment id,
   * date, user, text or revision.
   *
   * @param typeDescription SILV_COMMENT_TYPE_CODE.DESCRIPTION ({@code P_DESCRIPTION})
   * @param commentDate     {@code TO_CHAR(comment_date, 'YYYY-MM-DD')}
   * @param updateUserid    "Last Updated By"
   * @param statusLocked    as {@link ListView#statusLocked()}
   */
  public record Detail(
      CommentHeader header,
      String source,
      String type,
      String typeDescription,
      String silvMilestoneType,
      Long commentId,
      String commentDate,
      String updateUserid,
      String commentText,
      Long revisionCount,
      boolean statusLocked) {}

  /**
   * RESULTS132 Save. {@code revisionCount} null = ADD, otherwise CHANGE of the
   * comment in the URL (legacy {@code SAVE}: {@code P_REVISION_COUNT IS NOT NULL}).
   */
  public record SaveRequest(
      String source,
      String type,
      Long stockingStandardUnitId,
      Long activityTreatmentUnitId,
      String silvMilestoneType,
      Long revisionCount,
      String commentText) {

    CommentOwner owner(long openingId) {
      return new CommentOwner(source, openingId, stockingStandardUnitId, activityTreatmentUnitId,
          silvMilestoneType, null);
    }
  }
}
