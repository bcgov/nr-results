package ca.bc.gov.nrs.results.api.projects;

/**
 * RESULTS520 Projects Search criteria (legacy {@code ProjectSearchBean}; docs/legacy/screens.md "P520"). Every
 * value is the text the form posted; null is "".
 *
 * @param searchProjectId   Project Id (full or partial business key)
 * @param clientNumber      Contractor (client number or acronym, as typed)
 * @param orgUnitNo         Org Unit (ORG_UNIT_NO)
 * @param adminZone         Admin Zone (DIST_ADMIN_ZONE)
 * @param dateSearchType    START, COMPLETE or UPDATE (the select had no blank option: START by default)
 * @param dateFrom          {@code YYYY-MM-DD}
 * @param dateTo            {@code YYYY-MM-DD}
 * @param projectStatusCode SILV_PROJECT_STATUS_CODE
 * @param projectTypeCode   SILV_BASE_CODE ("Project Type")
 * @param totalBidPriceFrom Total Bid From
 * @param totalBidPriceTo   Total Bid To
 */
public record Proj520Request(
    String searchProjectId,
    String clientNumber,
    String orgUnitNo,
    String adminZone,
    String dateSearchType,
    String dateFrom,
    String dateTo,
    String projectStatusCode,
    String projectTypeCode,
    String totalBidPriceFrom,
    String totalBidPriceTo) {

  public Proj520Request {
    searchProjectId = nz(searchProjectId);
    clientNumber = nz(clientNumber);
    orgUnitNo = nz(orgUnitNo);
    adminZone = nz(adminZone);
    // ProjectSearchBean getters trimmed the date type only.
    dateSearchType = nz(dateSearchType).trim();
    dateFrom = nz(dateFrom);
    dateTo = nz(dateTo);
    projectStatusCode = nz(projectStatusCode);
    projectTypeCode = nz(projectTypeCode);
    totalBidPriceFrom = nz(totalBidPriceFrom);
    totalBidPriceTo = nz(totalBidPriceTo);
  }

  /** The same criteria with the contractor replaced by the resolved client number. */
  Proj520Request withClient(String resolved) {
    return new Proj520Request(searchProjectId, resolved, orgUnitNo, adminZone, dateSearchType, dateFrom, dateTo,
        projectStatusCode, projectTypeCode, totalBidPriceFrom, totalBidPriceTo);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
