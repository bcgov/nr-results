package ca.bc.gov.nrs.results.api.opening.add;

/**
 * RESULTS302 Add New Opening Save: the {@code Results302AddOpeningBean} fields as typed.
 * {@code adminDistrictNo} is the Org Unit select's ORG_UNIT_NO; {@code approveDate} is
 * {@code YYYY-MM-DD}; {@code includeExhibitAInd} is "Y" when the box is checked.
 */
public record AddOpeningRequest(
    String adminDistrictNo,
    String openCategoryCode,
    String openingNumber1,
    String openingNumber2,
    String openingNumber3,
    String openingNumber4,
    String openingLocnName,
    String forestFileId,
    String cuttingPermitId,
    String cutBlockId,
    String maxAllowPermntAccessPct,
    String openingGrossArea,
    String approveDate,
    String prevStandTypeCode,
    String prevTreeSpp1Code,
    String prevTreeSpp2Code,
    String ageClassCode,
    String prevHeightClassCode,
    String prevStockingClassCode,
    String prevSiteIndex,
    String prevSiteIndexSourceCode,
    String includeExhibitAInd) {}
