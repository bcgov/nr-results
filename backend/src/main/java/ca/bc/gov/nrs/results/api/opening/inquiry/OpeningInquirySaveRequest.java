package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS301 Save: the editable {@code saveBean} fields as typed (strings, as the
 * legacy form posted them), the loaded {@code OPENING.REVISION_COUNT} and the
 * key-changed payload ({@code useOpening().keyCheck()}).
 *
 * <p>Fields the screen shows read-only for this user are ignored by the server
 * and taken from the database, as legacy's disabled controls were not posted:
 * SP Exempt (SYSTEM_ADMIN only), Opening Status (only when the status select is
 * enabled), TSB (only when {@code tsbDisplayOnly = 'N'}) and Include Exhibit A
 * Spatial (only for a WL category).
 */
public record OpeningInquirySaveRequest(
    TombstoneKeyCheck keyCheck,
    Long revisionCount,
    String openingNumber1,
    String openingNumber2,
    String openingNumber3,
    String openingNumber4,
    String licenseeOpeningId,
    String spExemptInd,
    String openingStatusCode,
    String openCategoryCode,
    String distAdminZone,
    String tsbNumber,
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
    String includeExhibitAInd) {}
