package ca.bc.gov.nrs.results.api.inbox;

/**
 * RESULTS201 Inbox Search criteria (docs/legacy/screens.md "RESULTS201 Inbox Search", Fields). Values as typed;
 * the service applies legacy {@code forceFormats}.
 *
 * @param orgUnitNo       {@code dataBean.p_admin_district_no}
 * @param openingNumber1  opening number part 1 (mapsheet grid and letter)
 * @param openingNumber2  part 2 (square)
 * @param openingNumber3  part 3 (quad.sub-quad)
 * @param openingNumber4  part 4 (number)
 * @param openingId       {@code p_opening_id} (integer)
 * @param licenseeOpeningId {@code p_licensee_opening_id} ({@code LIKE value%})
 * @param clientNumber    client (number or acronym); ignored for a licensee (locked to their own client)
 * @param clientLocnCode  client location
 * @param licenceNo       {@code p_licence_no} ({@code LIKE value%})
 * @param cuttingPermitId CP
 * @param timberMark      timber mark
 * @param cutBlockId      cut block
 * @param statusCode      {@code p_opening_status_code}: "", AMG, AMD, DFT, SUB or RELIEF
 * @param xmlFileName     {@code RESULTS_ELECTRONIC_SUBMISSION.USER_FILENAME}
 * @param standardsId     {@code p_standards_id} (integer)
 * @param sortBy          T (type, default) or S (submitted date)
 * @param preapproved     {@code p_preapproved_ind = 'Y'}: only pre-approved rows, bulk-approve mode
 */
public record Inbox201SearchRequest(
    String orgUnitNo,
    String openingNumber1,
    String openingNumber2,
    String openingNumber3,
    String openingNumber4,
    String openingId,
    String licenseeOpeningId,
    String clientNumber,
    String clientLocnCode,
    String licenceNo,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId,
    String statusCode,
    String xmlFileName,
    String standardsId,
    String sortBy,
    boolean preapproved) {

  public Inbox201SearchRequest {
    orgUnitNo = nz(orgUnitNo);
    openingNumber1 = nz(openingNumber1);
    openingNumber2 = nz(openingNumber2);
    openingNumber3 = nz(openingNumber3);
    openingNumber4 = nz(openingNumber4);
    openingId = nz(openingId).trim();
    licenseeOpeningId = nz(licenseeOpeningId);
    clientNumber = nz(clientNumber);
    clientLocnCode = nz(clientLocnCode);
    licenceNo = nz(licenceNo);
    cuttingPermitId = nz(cuttingPermitId);
    timberMark = nz(timberMark);
    cutBlockId = nz(cutBlockId);
    statusCode = nz(statusCode);
    xmlFileName = nz(xmlFileName);
    standardsId = nz(standardsId).trim();
    sortBy = "S".equals(sortBy) ? "S" : "T";
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
