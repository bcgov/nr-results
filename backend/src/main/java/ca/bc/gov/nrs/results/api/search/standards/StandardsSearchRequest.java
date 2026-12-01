package ca.bc.gov.nrs.results.api.search.standards;

/**
 * RESULTS501 Standards Search criteria (results501StdsSrch.jsp, form 0).
 * Strings as the legacy form posted them; blank means not given.
 *
 * @param orgUnitNo                 {@code dataBean.p_org_unit_no} (ORG_UNIT_NO from sil.lookup.orgunit)
 * @param clientNumber              {@code clientDisplayField.id}: a client number or acronym
 * @param standardsRegimeId         "Standards ID"; when given, every criterion except FSP ID and
 *                                  Default Standards Indicator is ignored
 * @param defaultInd                "" / Y / N
 * @param becSiteSeriesPhaseCd      the BEC row's "Site Phase" (matched against BEC_SITE_TYPE)
 */
public record StandardsSearchRequest(
    String orgUnitNo,
    String clientNumber,
    String standardsRegimeId,
    String standardsRegimeName,
    String fspId,
    String defaultInd,
    String standardsObjective,
    String geographicDescription,
    String preferredSpecies,
    String acceptableSpecies,
    String standardsRegimeStatusCode,
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeriesCd,
    String becSiteSeriesPhaseCd,
    String becSeral) {

  public StandardsSearchRequest {
    orgUnitNo = nz(orgUnitNo);
    clientNumber = nz(clientNumber);
    standardsRegimeId = nz(standardsRegimeId);
    standardsRegimeName = nz(standardsRegimeName);
    fspId = nz(fspId);
    defaultInd = nz(defaultInd);
    standardsObjective = nz(standardsObjective);
    geographicDescription = nz(geographicDescription);
    preferredSpecies = nz(preferredSpecies);
    acceptableSpecies = nz(acceptableSpecies);
    standardsRegimeStatusCode = nz(standardsRegimeStatusCode);
    bgcZoneCode = nz(bgcZoneCode);
    bgcSubzoneCode = nz(bgcSubzoneCode);
    bgcVariant = nz(bgcVariant);
    bgcPhase = nz(bgcPhase);
    becSiteSeriesCd = nz(becSiteSeriesCd);
    becSiteSeriesPhaseCd = nz(becSiteSeriesPhaseCd);
    becSeral = nz(becSeral);
  }

  /**
   * Legacy forceFormats() on Search (Results501StdsSrchForm.java:337-351), which
   * DBEntryForm.validate() ran before the validators: zone upper-cased,
   * subzone and phase lower-cased; nothing else.
   */
  public StandardsSearchRequest forceFormats() {
    return new StandardsSearchRequest(orgUnitNo, clientNumber, standardsRegimeId, standardsRegimeName, fspId,
        defaultInd, standardsObjective, geographicDescription, preferredSpecies, acceptableSpecies,
        standardsRegimeStatusCode, bgcZoneCode.toUpperCase(), bgcSubzoneCode.toLowerCase(), bgcVariant,
        bgcPhase.toLowerCase(), becSiteSeriesCd, becSiteSeriesPhaseCd, becSeral);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
