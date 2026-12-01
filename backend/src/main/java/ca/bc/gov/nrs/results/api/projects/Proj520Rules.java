package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.function.Supplier;

/**
 * The "Search" validators of RESULTS520 ({@code ProjectSearchValidationManager.initValidators}), in legacy order.
 * Every validator runs and adds at most one error; the total-bid validators are one chain (the first failure stops
 * it). docs/legacy/screens.md "P520".
 */
final class Proj520Rules {

  static final String DATE_FORMAT = "sil.error.usr.date.format";
  static final String MIN_DATE = "1899-12-31";
  static final String MAX_DATE = "2050-12-31";
  static final String ID_LABEL = "Project Id - Search Field";

  private Proj520Rules() {}

  /** All Search validators; {@code r.clientNumber()} is already resolved (number, "" or {@link ClientField#UNKNOWN}). */
  static Violations validate(Proj520Request r) {
    Violations v = new Violations();
    v.add(clientField(r.clientNumber()));
    v.add(LegacyValidators.date("dateFrom", r.dateFrom(), DATE_FORMAT, "From Date", "YYYY-MM-DD", false));
    v.add(LegacyValidators.date("dateTo", r.dateTo(), DATE_FORMAT, "To Date", "YYYY-MM-DD", false));
    v.add(dateRange("dateFrom", r.dateFrom(), "From Date"));
    v.add(dateRange("dateTo", r.dateTo(), "To Date"));
    v.add(LegacyValidators.dateLessOrEqual("dateFrom", r.dateFrom(), r.dateTo(), "sil.error.usr.field.lessthanequal",
        "From Date", "To Date"));
    v.add(requiredSearchFields(r));
    v.add(SilvProjectKey.validate("searchProjectId", r.searchProjectId(), ID_LABEL, false));
    v.add(totalBidChain(r.totalBidPriceFrom(), r.totalBidPriceTo()));
    return v;
  }

  /**
   * {@code Sil30ValidatingClientDisplayField} with no location: only a client not on file fails
   * ("Invalid Client / Client Location").
   */
  static RuleViolation clientField(String resolved) {
    return ClientField.UNKNOWN.equals(resolved.trim())
        ? RuleViolation.fieldError("clientNumber", "sil.web.error.field.client.invalid2", "Client Location")
        : null;
  }

  /**
   * {@code DateRangeValidator(form, field, label, "1899-12-31", "2050-12-31", false)}: a blank (trimmed) value
   * passes; otherwise the untrimmed text is compared as a string with the limits.
   */
  static RuleViolation dateRange(String field, String value, String label) {
    if (value == null || value.trim().isEmpty()) return null;
    if (value.compareTo(MIN_DATE) < 0 || MAX_DATE.compareTo(value) < 0) {
      return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, MIN_DATE, MAX_DATE);
    }
    return null;
  }

  /**
   * {@code RequiredSearchFieldsValidator}: a Project ID, or a Client Number, or an Org Unit plus one other
   * criterion (admin zone, either date, status, type, either bid). Values are not trimmed.
   */
  static RuleViolation requiredSearchFields(Proj520Request r) {
    if (!r.searchProjectId().isEmpty() || !r.clientNumber().isEmpty()) return null;
    if (!r.orgUnitNo().isEmpty()) {
      for (String s : List.of(r.adminZone(), r.dateFrom(), r.dateTo(), r.projectStatusCode(), r.projectTypeCode(),
          r.totalBidPriceFrom(), r.totalBidPriceTo())) {
        if (!s.isEmpty()) return null;
      }
    }
    return RuleViolation.error("sil.error.usr.required",
        "Project ID, Client Number or Org Unit and one other search criteria");
  }

  /**
   * The total-bid chain: float (From, To), range [0, 9999999.99] (From, To), 2 decimals (From, To), then
   * {@code TotalBidPriceToFromValidator} (To &gt;= From).
   */
  static RuleViolation totalBidChain(String from, String to) {
    List<Supplier<RuleViolation>> chain = List.of(
        () -> LegacyValidators.floatField("totalBidPriceFrom", from, "Total Bid From", false),
        () -> LegacyValidators.floatField("totalBidPriceTo", to, "Total Bid To", false),
        () -> LegacyValidators.floatRange("totalBidPriceFrom", from, "Total Bid From", 0.0, 9999999.99, false),
        () -> LegacyValidators.floatRange("totalBidPriceTo", to, "Total Bid To", 0.0, 9999999.99, false),
        () -> LegacyValidators.decimalPlaces("totalBidPriceFrom", from, "Total Bid From",
            "results.web.error.maxDecimalsExceeded", 2),
        () -> LegacyValidators.decimalPlaces("totalBidPriceTo", to, "Total Bid To",
            "results.web.error.maxDecimalsExceeded", 2),
        () -> totalBidToFrom(from, to));
    for (Supplier<RuleViolation> s : chain) {
      RuleViolation v = s.get();
      if (v != null) return v;
    }
    return null;
  }

  /** {@code TotalBidPriceToFromValidator}: with both values, From &gt; To fails. */
  static RuleViolation totalBidToFrom(String from, String to) {
    if (from.isEmpty() || to.isEmpty()) return null;
    if (Double.parseDouble(from) > Double.parseDouble(to)) {
      return RuleViolation.fieldError("totalBidPriceTo", "sil.error.usr.field.greaterthanOrEqual",
          "Total Bid Range To", "Total Bid Range From");
    }
    return null;
  }
}
