package ca.bc.gov.nrs.results.api.maps;

/**
 * The read-only header of the map screens (docs/legacy/screens.md "O335 / O336 / O337 / O342"),
 * texts as the packages returned them ("" for NULL).
 *
 * @param orgUnitName         District: {@code Sil_Get_Org_Unit_Code(geo_district_no) || ' - ' || Sil_Get_Org_Desc(...)}
 * @param forestFileId        Licence: prime CUT_BLOCK_OPEN_ADMIN.forest_file_id
 * @param openingNumber       Opening Num: the formatted mapsheet opening number
 * @param openingLocnName     Location
 * @param cpTm                CP/Mark: {@code cutting_permit_id || '/' || timber_mark}
 * @param openingId           Opening Id
 * @param clientName          Client: {@code Sil_Get_Client_Name} of the licence's 'A' client
 * @param cutBlockId          Block
 * @param grossArea           Gross Area: CBOA opening_gross_area (336: the land status total)
 * @param clientLocnCode      Operation: client location (336: {@code acronym || ' - ' || location})
 * @param date                Date: the submission timestamp (336: the land status date)
 * @param atuCompletionDate   337 Completion Date ("" elsewhere)
 * @param activityArea        337 Area Treated: {@code treatment_amount || ' ' || measurement code} ("" elsewhere)
 */
public record MapGeoHeader(
    String orgUnitName,
    String forestFileId,
    String openingNumber,
    String openingLocnName,
    String cpTm,
    String openingId,
    String clientName,
    String cutBlockId,
    String grossArea,
    String clientLocnCode,
    String date,
    String atuCompletionDate,
    String activityArea) {

  /** The same header with the 336 land status values. */
  MapGeoHeader withLandStatus(String area, String operation, String landStatusDate) {
    return new MapGeoHeader(orgUnitName, forestFileId, openingNumber, openingLocnName, cpTm, openingId, clientName,
        cutBlockId, area, operation, landStatusDate, atuCompletionDate, activityArea);
  }
}
