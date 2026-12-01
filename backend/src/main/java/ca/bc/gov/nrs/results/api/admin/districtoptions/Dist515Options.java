package ca.bc.gov.nrs.results.api.admin.districtoptions;

/**
 * RESULTS515 District Options of one district (legacy {@code biz.DistrictOptions}; RESULTS_DISTRICT_PROFILE).
 *
 * @param orgUnitNo          the district loaded; null when none (legacy blanked an unknown or expired org unit)
 * @param orgUnitCode        ORG_UNIT_CODE
 * @param orgUnitName        ORG_UNIT_NAME
 * @param openingNoGenerate  GEN_OPENING_NUMBER_IND ("Y" = Autogenerate Opening Numbers; "" when no profile row)
 * @param inboxNotifierEmail INBOX_NOTIFIER_EMAIL_ADDRESS
 * @param revisionCount      null when the district has no profile row yet (Save then adds one)
 * @param canSave            legacy {@code getSaveEnabled()}: a district is loaded
 */
public record Dist515Options(
    Long orgUnitNo,
    String orgUnitCode,
    String orgUnitName,
    String openingNoGenerate,
    String inboxNotifierEmail,
    Long revisionCount,
    boolean canSave) {

  static Dist515Options none() {
    return new Dist515Options(null, "", "", "", "", null, false);
  }
}
