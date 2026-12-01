package ca.bc.gov.nrs.results.api.admin.districtoptions;

/**
 * RESULTS515 Save.
 *
 * @param searchOrgUnitNo    the District select as it is now ({@code searchOrgUnitNo})
 * @param orgUnitNo          the district loaded by Go (hidden {@code districtOptions.orgUnitNo})
 * @param openingNoGenerate  "Y" when Autogenerate Opening Numbers is checked (anything else is "N")
 * @param inboxNotifierEmail District Inbox Email
 * @param revisionCount      hidden {@code districtOptions.revisionCount}; null adds the profile row
 */
public record Dist515SaveRequest(
    Long searchOrgUnitNo,
    Long orgUnitNo,
    String openingNoGenerate,
    String inboxNotifierEmail,
    Long revisionCount) {}
