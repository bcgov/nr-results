package ca.bc.gov.nrs.results.api.opening.comment;

/**
 * What a silviculture comment belongs to: legacy {@code P_SILV_COMMENT_SOURCE}
 * plus the owner keys the 13x screens carried in the ResultsBucket
 * (docs/legacy/business-rules-java.md §12). The source picks the link table:
 *
 * <table>
 *   <caption>source to link table</caption>
 *   <tr><td>OPEN</td><td>OPENING_COMMENT_LINK (opening id)</td></tr>
 *   <tr><td>SU, type not MILSTONE</td><td>STOCKING_COMMENT_LINK (stocking standard unit id)</td></tr>
 *   <tr><td>SU, type MILSTONE</td><td>STOCKING_MILESTONE_CMT_LINK (SSU id + milestone type)</td></tr>
 *   <tr><td>RSLT</td><td>ACTIVITY_TU_COMMENT_LINK (activity treatment unit id)</td></tr>
 *   <tr><td>PROJ</td><td>SILV_PROJECT_COMMENT_LINK (silviculture project id)</td></tr>
 * </table>
 *
 * @param source                  SILV_COMMENT_SOURCE_CODE: OPEN, SU, RSLT or PROJ
 * @param openingId               the opening (all sources but PROJ)
 * @param stockingStandardUnitId  STOCKING_STANDARD_UNIT_ID (SU)
 * @param activityTreatmentUnitId ACTIVITY_TREATMENT_UNIT_ID (RSLT)
 * @param silvMilestoneType       SILV_MILESTONE_TYPE_CODE (SU + MILSTONE)
 * @param silvicultureProjectId   SILVICULTURE_PROJECT_ID (PROJ)
 */
public record CommentOwner(
    String source,
    Long openingId,
    Long stockingStandardUnitId,
    Long activityTreatmentUnitId,
    String silvMilestoneType,
    Long silvicultureProjectId) {

  public static final String OPEN = "OPEN";
  public static final String SU = "SU";
  public static final String RSLT = "RSLT";
  public static final String PROJ = "PROJ";
  /** The comment type stored in STOCKING_MILESTONE_CMT_LINK. */
  public static final String MILESTONE_TYPE = "MILSTONE";

  public CommentOwner {
    source = blankToNull(source);
    silvMilestoneType = blankToNull(silvMilestoneType);
  }

  /** Opening comments (RESULTS130 / 301 "Opening Comments"). */
  public static CommentOwner opening(long openingId) {
    return new CommentOwner(OPEN, openingId, null, null, null, null);
  }

  static String blankToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
