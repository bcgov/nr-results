package ca.bc.gov.nrs.results.api.search.opening;

/**
 * SIL56 Opening Tenure Search criteria (sil56OpenTenSrch.jsp). Strings as the
 * legacy form posted them; blank means not given.
 *
 * @param dateType one of "", Disturbance, Regen Delay, Free Growing, Update
 * @param dateFrom yyyy-MM-dd (legacy form field date_from)
 * @param dateTo   yyyy-MM-dd (legacy form field date_to)
 * @param sortBy   O (opening, default) or L (licence)
 * @param includeOtherViewableCategories legacy p_include_all_p87_ind
 */
public record OpeningSearchRequest(
    String orgUnitNo,
    String clientNumber,
    String clientLocnCode,
    String openingNumber1,
    String openingNumber2,
    String openingNumber3,
    String openingNumber4,
    String forestFileId,
    String openingId,
    String licenseeOpeningId,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId,
    String blockStatus,
    String openCategoryCode,
    String openingStatusCode,
    String dateType,
    String dateFrom,
    String dateTo,
    String sortBy,
    boolean includeOtherViewableCategories) {

  public OpeningSearchRequest {
    orgUnitNo = nz(orgUnitNo);
    clientNumber = nz(clientNumber);
    clientLocnCode = nz(clientLocnCode);
    openingNumber1 = nz(openingNumber1);
    openingNumber2 = nz(openingNumber2);
    openingNumber3 = nz(openingNumber3);
    openingNumber4 = nz(openingNumber4);
    forestFileId = nz(forestFileId);
    openingId = nz(openingId);
    licenseeOpeningId = nz(licenseeOpeningId);
    cuttingPermitId = nz(cuttingPermitId);
    timberMark = nz(timberMark);
    cutBlockId = nz(cutBlockId);
    blockStatus = nz(blockStatus);
    openCategoryCode = nz(openCategoryCode);
    openingStatusCode = nz(openingStatusCode);
    dateType = nz(dateType);
    dateFrom = nz(dateFrom);
    dateTo = nz(dateTo);
    sortBy = nz(sortBy).isEmpty() ? "O" : sortBy;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
