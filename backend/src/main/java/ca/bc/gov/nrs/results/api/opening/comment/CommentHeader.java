package ca.bc.gov.nrs.results.api.opening.comment;

/**
 * The read-only header of RESULTS130/131/132, exactly as their GET selected it
 * ({@code ""} for NULL). Opening mode fills the opening fields (plus
 * {@code standardsUnitId} for SU); project mode (source PROJ) fills
 * {@code projectId}, {@code status}, {@code clientNumber}, {@code clientName}
 * and {@code orgDescription} only.
 *
 * @param orgDescription  {@code org_unit_code || ' - ' || org_unit_name}
 * @param clientNumber    prime licence's 'A' client (project: contractor)
 * @param clientLocn      its location
 * @param clientName      V_CLIENT_PUBLIC.CLIENT_NAME (project: SIL_GET_CLIENT_NAME)
 * @param openingId       the opening id
 * @param openingNo       legacy formatted mapsheet opening number
 * @param forestFileId    prime licence
 * @param cuttingPermitId prime CP
 * @param cutBlockId      prime cut block
 * @param openCategory    OPENING.OPEN_CATEGORY_CODE
 * @param status          OPENING_STATUS_CODE.DESCRIPTION (project: SILV_PROJECT_STATUS_CODE.DESCRIPTION)
 * @param openingLocnName OPENING.OPENING_LOCN_NAME
 * @param standardsUnitId STOCKING_STANDARD_UNIT.STANDARDS_UNIT_ID (SU only)
 * @param projectId       business project id (PROJ only)
 */
public record CommentHeader(
    String orgDescription,
    String clientNumber,
    String clientLocn,
    String clientName,
    String openingId,
    String openingNo,
    String forestFileId,
    String cuttingPermitId,
    String cutBlockId,
    String openCategory,
    String status,
    String openingLocnName,
    String standardsUnitId,
    String projectId) {}
