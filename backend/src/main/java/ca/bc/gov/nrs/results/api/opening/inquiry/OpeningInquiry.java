package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * RESULTS301 Opening Inquiry data: the OUT parameters of
 * {@code RESULTS_301_OPENING_INQUIRY.GET} (the header fields below the
 * tombstone), as legacy texts ({@code ""} for NULL). The tombstone itself
 * (status, client, areas) comes from {@code GET /openings/{id}/tombstone}.
 *
 * @param openingNumber1      {@code P_O_OPENING_NUMBER_1} = {@code LPAD(mapsheet_grid,3)||mapsheet_letter}
 * @param tsbDisplayOnly      {@code P_TSB_DISPLAY_ONLY}: "N" when the TSB is editable (no PFU management unit)
 * @param revisionCount       {@code OPENING.REVISION_COUNT} (send back on Save / Retire)
 * @param maps                cursor {@code P_RESULTS}: the OVL map images
 * @param messages            confirmations after a write ("Save successful." etc.), empty on a plain GET
 */
public record OpeningInquiry(
    long openingId,
    String openingNumber1,
    String openingNumber2,
    String openingNumber3,
    String openingNumber4,
    String licenseeOpeningId,
    String spExemptInd,
    String openCategoryCode,
    String openCategoryDesc,
    String tenureAdminOrgNo,
    String tenureAdminOrgDesc,
    String tenureTypeCode,
    String tenureTypeDesc,
    String blockStatusSt,
    String blockStatusDesc,
    String adminDistrictNo,
    String adminDistrictDesc,
    String tsbNumber,
    String tsbDescriptionDisplay,
    String tsbDisplayOnly,
    String mgmtUnitTypeCode,
    String mgmtUnitTypeDesc,
    String mgmtUnitId,
    String mgmtUnitIdDesc,
    String actHarvStartDt,
    String prevStandTypeCode,
    String prevTreeSpp1Code,
    String prevTreeSpp2Code,
    String ageClassCode,
    String prevHeightClassCode,
    String prevStockingClassCode,
    String prevSiteIndex,
    String prevSiteIndexSourceCode,
    String maxAllowPermntAccessPct,
    String openingGrossArea,
    String updateUserid,
    String updateTimestamp,
    Long revisionCount,
    String distAdminZone,
    String openingLocnName,
    String originalApproval,
    String postHarvOverdueInd,
    String regenOverdueInd,
    String freeGrowOverdueInd,
    String commentInd,
    String openingSpatialDate,
    String silvMapCategoryCode,
    String spatialInd,
    String isBcTimberSales,
    String currentAmendment,
    Milestones milestones,
    String frpaAppInd,
    List<MapImage> maps,
    List<UiMessage> messages) {

  /** {@code GET_MILESTONE_INFORMATION}: PH/RG/FG declared/due/offset texts. */
  public record Milestones(
      String phDeclaredInd,
      String phDeclaredDate,
      String rgDueDate,
      String rgDeclaredInd,
      String rgDeclaredDate,
      String rgOffsetYrs,
      String fgDueDate,
      String fgDeclaredInd,
      String fgDeclaredDate,
      String fgOffsetYrs,
      String extentFeasibleDeclaredInd) {}

  /** One {@code OPENING_MAP_IMAGE} OVL row: id, {@code convert_to_char(entry_timestamp)}, render-complete flag. */
  public record MapImage(String openingMapImageId, String openingMapDate, String ovlInd) {}

  /** The same data with the write's confirmation messages. */
  public OpeningInquiry withMessages(List<UiMessage> m) {
    return new OpeningInquiry(openingId, openingNumber1, openingNumber2, openingNumber3, openingNumber4,
        licenseeOpeningId, spExemptInd, openCategoryCode, openCategoryDesc, tenureAdminOrgNo, tenureAdminOrgDesc,
        tenureTypeCode, tenureTypeDesc, blockStatusSt, blockStatusDesc, adminDistrictNo, adminDistrictDesc, tsbNumber,
        tsbDescriptionDisplay, tsbDisplayOnly, mgmtUnitTypeCode, mgmtUnitTypeDesc, mgmtUnitId, mgmtUnitIdDesc,
        actHarvStartDt, prevStandTypeCode, prevTreeSpp1Code, prevTreeSpp2Code, ageClassCode, prevHeightClassCode,
        prevStockingClassCode, prevSiteIndex, prevSiteIndexSourceCode, maxAllowPermntAccessPct, openingGrossArea,
        updateUserid, updateTimestamp, revisionCount, distAdminZone, openingLocnName, originalApproval,
        postHarvOverdueInd, regenOverdueInd, freeGrowOverdueInd, commentInd, openingSpatialDate, silvMapCategoryCode,
        spatialInd, isBcTimberSales, currentAmendment, milestones, frpaAppInd, maps, List.copyOf(m));
  }
}
