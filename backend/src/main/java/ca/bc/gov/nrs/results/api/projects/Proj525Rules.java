package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The Struts-side rules of RESULTS525: {@code MaintainProjectsValidationManager} (one validator list per button,
 * legacy order, each adding at most one error; "Go" is a chain) and the user permission of
 * {@code MaintainProjectsButtonManager.getUserPermission}. docs/legacy/screens.md "P525".
 */
final class Proj525Rules {

  static final String DATE_FORMAT = "sil.error.usr.date.format";
  static final String MIN_DATE = "1899-12-31";
  static final String MAX_DATE = "2050-12-31";
  static final String SEARCH_LABEL = "Project Id - Search Field";

  private Proj525Rules() {}

  /** "Go": Project Id required, then {@code ProjectIdValidator} with every piece required (a chain). */
  static RuleViolation go(String searchProjectId) {
    RuleViolation required = LegacyValidators.required("searchProjectId", searchProjectId, SEARCH_LABEL);
    return required != null ? required : SilvProjectKey.validate("searchProjectId", searchProjectId, SEARCH_LABEL,
        true);
  }

  /**
   * "Save": the client field, Org Unit, Project Type, sequence, Viewing / Start Date format and range, view &lt;=
   * start, overhead cost (float, decimals, range), {@code ClientNumValidator}, {@code StatusCodeValidator},
   * Unit Bid Code.
   *
   * @param r                the request (org unit / type as they will be saved)
   * @param resolvedClient   the client field after resolution (number, "" or {@link ClientField#UNKNOWN})
   * @param unitCompletions  the completion date text of each project unit ("" for none)
   */
  static Violations save(Proj525Requests.Save r, String resolvedClient, List<String> unitCompletions) {
    Violations v = new Violations();
    if (ClientField.UNKNOWN.equals(resolvedClient)) {
      v.add(RuleViolation.fieldError("clientNumber", "sil.web.error.field.client.invalid2", "Client Location"));
    }
    v.add(LegacyValidators.required("orgUnitNo", r.orgUnitNo(), "Org Unit"));
    v.add(LegacyValidators.required("silvBaseCode", r.silvBaseCode(), "Project Type"));
    v.add(sequence(r.projectSequence()));
    v.add(LegacyValidators.date("viewDate", r.viewDate(), DATE_FORMAT, "Viewing Date", "YYYY-MM-DD", false));
    v.add(LegacyValidators.date("startDate", r.startDate(), DATE_FORMAT, "Start Date", "YYYY-MM-DD", true));
    v.add(dateRange("viewDate", r.viewDate(), "View Date"));
    v.add(dateRange("startDate", r.startDate(), "Start Date"));
    v.add(LegacyValidators.dateLessOrEqual("viewDate", r.viewDate(), r.startDate(),
        "sil.error.usr.field.lessthanequal", "View Date", "Start Date"));
    v.add(LegacyValidators.floatField("totalOverheadCost", r.totalOverheadCost(), "Total Overhead Cost", false));
    v.add(LegacyValidators.decimalPlaces("totalOverheadCost", r.totalOverheadCost(), "Total Overhead Cost",
        "results.web.error.maxDecimalsExceeded", 2));
    v.add(LegacyValidators.floatRange("totalOverheadCost", r.totalOverheadCost(), "Total Overhead Cost", 0.0,
        9999999.99, false));
    v.add(contractor(resolvedClient, unitCompletions));
    v.add(status(r.projectStatusCode(), unitCompletions));
    v.add(LegacyValidators.required("unitBidCode", r.unitBidCode(), "Unit Bid Code"));
    return v;
  }

  /** {@code AlphaNumericValidator(.., "Project Number portion of Project ID", required=true)}. */
  static RuleViolation sequence(String s) {
    if (s == null || s.trim().isEmpty()) {
      return RuleViolation.fieldError("projectSequence", "sil.error.usr.required",
          "Project Number portion of Project ID");
    }
    return LegacyValidators.alphaNumeric("projectSequence", s, "Project Number portion of Project ID");
  }

  /** {@code DateRangeValidator(.., "1899-12-31", "2050-12-31", false)}: string compare of the untrimmed value. */
  static RuleViolation dateRange(String field, String value, String label) {
    if (value == null || value.trim().isEmpty()) return null;
    if (value.compareTo(MIN_DATE) < 0 || MAX_DATE.compareTo(value) < 0) {
      return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, MIN_DATE, MAX_DATE);
    }
    return null;
  }

  /** {@code ClientNumValidator}: an activity with a completion date needs a Contractor. */
  static RuleViolation contractor(String client, List<String> unitCompletions) {
    boolean anyComplete = unitCompletions.stream().anyMatch(d -> d != null && !d.isEmpty());
    if (anyComplete && (client == null || client.isEmpty())) {
      return RuleViolation.fieldError("clientNumber", "sil.error.usr.required", "Contractor");
    }
    return null;
  }

  /**
   * {@code StatusCodeValidator}, first failing check only: no activity and Active/Complete; all activities complete
   * and Planned/Active; any complete and Planned; any incomplete and Complete/Cancelled.
   */
  static RuleViolation status(String status, List<String> unitCompletions) {
    int n = unitCompletions.size();
    long dates = unitCompletions.stream().filter(d -> d != null && !d.isEmpty()).count();
    String s = status == null ? "" : status;
    if (n == 0 && (s.equals(SilvProjectRules.ACTIVE) || s.equals(SilvProjectRules.COMPLETE))) {
      return field("results.web.error.project.status.notActiveComplete");
    }
    if (dates > 0 && dates == n && (s.equals(SilvProjectRules.PLANNED) || s.equals(SilvProjectRules.ACTIVE))) {
      return field("results.web.error.project.status.notPlannedActive");
    }
    if (dates > 0 && s.equals(SilvProjectRules.PLANNED)) return field("results.web.error.project.status.notPlanned");
    if (dates < n && (s.equals(SilvProjectRules.COMPLETE) || s.equals(SilvProjectRules.CANCELLED))) {
      return field("results.web.error.project.status.notCompleteCancelled");
    }
    return null;
  }

  private static RuleViolation field(String key) {
    return RuleViolation.fieldError("projectStatusCode", key);
  }

  /**
   * "Save Update" (the unit edit row): {@code UnitBidPriceValidator} (a TRE project takes its bid price per tree on
   * the planting stock), then float, decimals and range of Unit Bid Price.
   */
  static Violations saveUnit(String projectUnitBidCode, String unitBidPrice) {
    Violations v = new Violations();
    List<Supplier<RuleViolation>> all = List.of(
        () -> "TRE".equals(projectUnitBidCode) && !unitBidPrice.trim().isEmpty()
            ? RuleViolation.fieldError("unitBidPrice", "results.web.error.project.unitBidPriceInvalid") : null,
        () -> LegacyValidators.floatField("unitBidPrice", unitBidPrice, "Unit Bid Price", false),
        () -> LegacyValidators.decimalPlaces("unitBidPrice", unitBidPrice, "Unit Bid Price",
            "results.web.error.maxDecimalsExceeded", 2),
        () -> LegacyValidators.floatRange("unitBidPrice", unitBidPrice, "Unit Bid Price", 0.0, 9999999.99, false));
    for (Supplier<RuleViolation> s : all) v.add(s.get());
    return v;
  }

  /**
   * {@code getUserPermission()}: System Admin, or district jurisdiction over the project's org unit
   * ({@code getHasDistJurisdiction}: a district-level user only in their own district, any other level always), or
   * a user client number.
   */
  static boolean userPermission(UserContext user, boolean systemAdmin, String orgUnitNo) {
    if (systemAdmin || user.hasClient()) return true;
    if (!"D".equals(user.orgLevel())) return true;
    String own = user.orgUnitNo() == null ? "" : user.orgUnitNo().toString();
    return Objects.equals(own, orgUnitNo == null ? "" : orgUnitNo);
  }
}
