package ca.bc.gov.nrs.results.api.search.activity;

/**
 * RESULTS105 Activity Search criteria (results105ActivitySearch.jsp, bean
 * Results105ActivitySearchBean). Strings as the legacy form posted them; blank
 * means not given.
 *
 * @param orgUnit               legacy p_org_unit (ORG_UNIT_NO of a district)
 * @param distAdminZone         legacy p_dist_admin_zone; only applied with an org unit
 * @param projectId             legacy p_project_id, e.g. PL2006DAB0004
 * @param planCompDateFrom      yyyy-MM-dd
 * @param planCompDateTo        yyyy-MM-dd
 * @param activityStatusInd     U unassigned, A assigned, B both
 * @param resultsInd            R results, P planned, B both
 * @param licenseeNo            legacy p_licensee_no (the licence number, "Licence No")
 * @param fiaProjectId          "Intra-agency No"
 * @param includeOtherViewableCategories legacy p_include_all_p87_ind
 * @param sort                  O opening (default) or L licence
 * @param silvicultureProjectId "Activity Search and Select" mode (RESULTS525 Add Activity): the project the
 *                              activities are picked for; blank in normal mode
 */
public record ActivitySearchRequest(
    String orgUnit,
    String distAdminZone,
    String clientNumber,
    String clientLocnCode,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String projectId,
    String planCompDateFrom,
    String planCompDateTo,
    String activityStatusInd,
    String resultsInd,
    String openingPart1,
    String openingPart2,
    String openingPart3,
    String openingPart4,
    String licenseeNo,
    String openingId,
    String licenseeOpeningId,
    String cuttingPermit,
    String timberMark,
    String actFundSrceCode,
    String cutBlockId,
    String fiaProjectId,
    String openCategoryCode,
    boolean includeOtherViewableCategories,
    String sort,
    String silvicultureProjectId) {

  public ActivitySearchRequest {
    orgUnit = nz(orgUnit);
    distAdminZone = nz(distAdminZone);
    clientNumber = nz(clientNumber);
    clientLocnCode = nz(clientLocnCode);
    silvBaseCode = nz(silvBaseCode);
    silvTechniqueCode = nz(silvTechniqueCode);
    silvMethodCode = nz(silvMethodCode);
    projectId = nz(projectId);
    planCompDateFrom = nz(planCompDateFrom);
    planCompDateTo = nz(planCompDateTo);
    activityStatusInd = nz(activityStatusInd);
    resultsInd = nz(resultsInd);
    openingPart1 = nz(openingPart1);
    openingPart2 = nz(openingPart2);
    openingPart3 = nz(openingPart3);
    openingPart4 = nz(openingPart4);
    licenseeNo = nz(licenseeNo);
    openingId = nz(openingId);
    licenseeOpeningId = nz(licenseeOpeningId);
    cuttingPermit = nz(cuttingPermit);
    timberMark = nz(timberMark);
    actFundSrceCode = nz(actFundSrceCode);
    cutBlockId = nz(cutBlockId);
    fiaProjectId = nz(fiaProjectId);
    openCategoryCode = nz(openCategoryCode);
    sort = nz(sort);
    silvicultureProjectId = nz(silvicultureProjectId);
  }

  /** Select mode: arrived from RESULTS525 with a project (legacy p_silviculture_project_id set). */
  public boolean selectMode() {
    return !silvicultureProjectId.isEmpty();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
