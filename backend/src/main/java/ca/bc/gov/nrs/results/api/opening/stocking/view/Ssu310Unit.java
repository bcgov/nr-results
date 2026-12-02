package ca.bc.gov.nrs.results.api.opening.stocking.view;

import java.util.List;

/**
 * One row of the RESULTS310 cursor (one SU), with legacy's display texts ({@code ""} for NULL).
 *
 * @param stockingStandardUnitId   SSU.STOCKING_STANDARD_UNIT_ID (the id 311 / 312 / comments use)
 * @param standardsUnitId          "SU:" (SSU.STANDARDS_UNIT_ID)
 * @param netArea                  "Net Area To Be Reforested (ha):"
 * @param maxAllowSoilDistPct      "Max Soil Disturbance:" (the screen adds "%" when not blank)
 * @param expiryDate               regime expiry date (YYYY-MM-DD)
 * @param bgcZoneCode              BEC row (STOCKING_ECOLOGY)
 * @param bgcSubzoneCode           BEC row
 * @param bgcVariant               BEC row
 * @param bgcPhase                 BEC row
 * @param becSiteSeries            BEC row (Java {@code bec_site_series_cd})
 * @param becSiteType              BEC row (Java {@code bec_site_series_phase_cd})
 * @param becSeral                 BEC row
 * @param regenObligationInd       'N' when the SU has an NR milestone, 'Y' when it has others, "" with none
 * @param openingAmendmentNumber   "Amendment #:" (always blank while the opening is AMD/SUB, as legacy)
 * @param standardsRegimeId        "Standards ID:"
 * @param standardsRegimeName      "Standards Name:"
 * @param additionalStandards      STANDARDS_REGIME.ADDITIONAL_STANDARDS (the RESULTS506 popup text)
 * @param additionalStandardsYn    "Additional Standards:" "Yes" / "No"
 * @param noRegenEarlyOffsetYrs    No Regen Obligations Early
 * @param noRegenLateOffsetYrs     No Regen Obligations Late
 * @param regenDelayOffsetYrs      Regen Obligations Delay
 * @param freeGrowingEarlyOffsetYrs Regen Obligations Early
 * @param freeGrowingLateOffsetYrs Regen Obligations Late
 * @param revisionCountSsu         SSU.REVISION_COUNT
 * @param stockingEcologyId        STOCKING_ECOLOGY_ID
 * @param revisionCountSe          STOCKING_ECOLOGY.REVISION_COUNT
 * @param fspIdList                RESULTS_GET_FSP_ID_LIST (up to 4 ids, comma-separated)
 * @param fspLinks                 "FSP ID:" links ({@code FSPLinks.getFsp_Ids_As_Links})
 * @param attachmentsYn            "Attachment:" 'Y' / 'N' (regime attachments)
 * @param stdsRegimeIdDisplayOnly  RESULTS_MILESTONES_DECLARED: 'Y' when a milestone is declared
 * @param regenDate                RESULTS_MILESTONES_REGEN_DATE (RG due late date, YYYY-MM-DD)
 * @param commentYn                "Comment:" 'Y' / 'N' (RESULTS_GET_COMMENT)
 * @param silvCommentTypeCd        RESULTS_GET_COMMENT_CODE: the comment type the Comment link opens
 * @param fgDueLatePassed          true when an FG milestone of this SU (matched by SU label, as
 *                                 {@code Results310StockingStdsForm.milestoneDatesAcceptable}) has a
 *                                 due late month ({@code yyyy-MM}) whose first day is before now:
 *                                 Approved Variation and Amendment are then disabled
 */
public record Ssu310Unit(
    long stockingStandardUnitId,
    String standardsUnitId,
    String netArea,
    String maxAllowSoilDistPct,
    String expiryDate,
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeries,
    String becSiteType,
    String becSeral,
    String regenObligationInd,
    String openingAmendmentNumber,
    String standardsRegimeId,
    String standardsRegimeName,
    String additionalStandards,
    String additionalStandardsYn,
    String noRegenEarlyOffsetYrs,
    String noRegenLateOffsetYrs,
    String regenDelayOffsetYrs,
    String freeGrowingEarlyOffsetYrs,
    String freeGrowingLateOffsetYrs,
    String revisionCountSsu,
    String stockingEcologyId,
    String revisionCountSe,
    String fspIdList,
    List<Ssu310FspLink> fspLinks,
    String attachmentsYn,
    String stdsRegimeIdDisplayOnly,
    String regenDate,
    String commentYn,
    String silvCommentTypeCd,
    boolean fgDueLatePassed) {

  public Ssu310Unit {
    fspLinks = fspLinks == null ? List.of() : List.copyOf(fspLinks);
  }
}
