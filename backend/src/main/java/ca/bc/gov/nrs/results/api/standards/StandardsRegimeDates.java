package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;

/**
 * The effective / expiry date checks of the standards Save validators (StandardsValidationManager:
 * {@code DateValidator} "{0} must be a valid date in the format {1}.", {@code EffectiveLessThanExpiryDate}
 * "{0} must be less than or equal to {1}."). The 1900-2050 {@code ResultsDateYearValidator} is not applied: stored
 * dates outside it (e.g. FSP expiries) would then block an unchanged approval.
 *
 * <p>Legacy ran none of them on Approve / Not Approve (screens.md RESULTS205: the editable dates went to the
 * procedure as typed, and a bad date failed as "An unexpected error has occurred ..."). Applied here so the user
 * gets the legacy field message instead (register: Fix). Applied only to dates typed on RESULTS205; the inbox
 * approval passes the stored dates unchecked, as legacy did.
 */
final class StandardsRegimeDates {

  static final String EFFECTIVE = "Effective Date";
  static final String EXPIRY = "Expiry Date";
  static final String FORMAT_KEY = "sil.error.usr.date.format.general";

  private StandardsRegimeDates() {}

  /** Throws a 422 with every failing rule. */
  static void validate(String effectiveDate, String expiryDate) {
    Violations v = new Violations();
    v.add(LegacyValidators.date("effectiveDate", effectiveDate, FORMAT_KEY, EFFECTIVE, "YYYY-MM-DD", false));
    v.add(LegacyValidators.date("expiryDate", expiryDate, FORMAT_KEY, EXPIRY, "YYYY-MM-DD", false));
    if (v.isEmpty()) {
      v.add(LegacyValidators.dateLessOrEqual("effectiveDate", effectiveDate, expiryDate,
          "sil.error.usr.field.lessthanequal", EFFECTIVE, EXPIRY));
    }
    v.throwIfAny();
  }
}
