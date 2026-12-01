package ca.bc.gov.nrs.results.api.search.stdunit;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;

/**
 * RESULTS110 Standards Unit Search criteria (results110StdUnitSrch.jsp /
 * Results110StdUnitSrchBean). Values are trimmed, as the legacy bean setters
 * trimmed every value.
 *
 * @param dateType "" / {@code D} Disturbance / {@code RD} Regen Delay / {@code FG} Free Growing
 * @param sortBy   {@code O} opening / {@code L} licence number
 */
public record StandardsUnitSearchRequest(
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
    String openCategoryCode,
    String standardsId,
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeriesCd,
    String becSiteSeriesPhaseCd,
    String becSeral,
    String dateType,
    String dateFrom,
    String dateTo,
    String sortBy,
    boolean includeOtherViewableCategories) {

  public StandardsUnitSearchRequest {
    orgUnitNo = t(orgUnitNo);
    clientNumber = t(clientNumber);
    clientLocnCode = t(clientLocnCode);
    openingNumber1 = t(openingNumber1);
    openingNumber2 = t(openingNumber2);
    openingNumber3 = t(openingNumber3);
    openingNumber4 = t(openingNumber4);
    forestFileId = t(forestFileId);
    openingId = t(openingId);
    licenseeOpeningId = t(licenseeOpeningId);
    cuttingPermitId = t(cuttingPermitId);
    timberMark = t(timberMark);
    cutBlockId = t(cutBlockId);
    openCategoryCode = t(openCategoryCode);
    standardsId = t(standardsId);
    bgcZoneCode = t(bgcZoneCode);
    bgcSubzoneCode = t(bgcSubzoneCode);
    bgcVariant = t(bgcVariant);
    bgcPhase = t(bgcPhase);
    becSiteSeriesCd = t(becSiteSeriesCd);
    becSiteSeriesPhaseCd = t(becSiteSeriesPhaseCd);
    becSeral = t(becSeral);
    dateType = t(dateType);
    dateFrom = t(dateFrom);
    dateTo = t(dateTo);
    sortBy = t(sortBy);
  }

  public BecFields bec() {
    return new BecFields(bgcZoneCode, bgcSubzoneCode, bgcVariant, bgcPhase, becSiteSeriesCd, becSiteSeriesPhaseCd,
        becSeral);
  }

  private static String t(String s) {
    return s == null ? "" : s.trim();
  }
}
