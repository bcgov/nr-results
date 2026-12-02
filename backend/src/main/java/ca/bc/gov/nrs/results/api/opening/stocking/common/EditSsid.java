package ca.bc.gov.nrs.results.api.opening.stocking.common;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * {@code RESULTS_STANDARDS.edit_ssid} (nr-mof-db {@code PACKAGE_BODIES/V9.00880__RESULTS_STANDARDS.sql} :275-480),
 * the regime checks shared by {@code edit_standard} (RESULTS311) and {@code edit_standard_amd} (RESULTS312). Both
 * read the same tables (STANDARDS_REGIME, its client and org unit lists, and the live STOCKING_STANDARD_UNIT for
 * {@code prev_standard_cur}); each screen supplies them through its own DAO, so only the rule logic is here.
 *
 * <p>Order (each appends, only "not found" stops): {@code regimeNRF}; not APP {@code regimeAPP}; expired or not yet
 * effective and "changed" {@code regimeExpired}; a client given, "changed", the regime has clients and not this one
 * {@code regimeClient}; the opening's admin district not covered {@code regimeDistrict} (always checked).
 */
public final class EditSsid {

  private EditSsid() {}

  /** {@code c_ssid}: the regime's status, whether today is outside its effective..expiry range, its client count. */
  public record RegimeFacts(String statusCode, boolean notCurrent, long clients) {}

  /** {@code prev_standard_cur} on the live STOCKING_STANDARD_UNIT: whether the SU exists and its regime. */
  public record Prior(boolean found, BigDecimal regimeId) {}

  /**
   * "Changed": the live SU exists with a different or no regime, or the action is not 'U' (an insert). RESULTS312
   * always passes 'U'; RESULTS311 passes 'I' for a new SU.
   */
  public static boolean changed(Prior prior, BigDecimal regime, String action) {
    boolean found = prior.found();
    BigDecimal prev = prior.regimeId();
    return (found && prev != null && prev.compareTo(regime) != 0) || (found && prev == null) || !"U".equals(action);
  }

  /**
   * Appends the {@code edit_ssid} violations to {@code out}.
   *
   * @param regime          the regime id entered (not null: callers skip edit_ssid without one)
   * @param facts           {@code c_ssid} for the regime, null when it does not exist
   * @param prior           read only after the regime is found (as {@code prev_standard_cur} was)
   * @param action          {@code p_edit_ssid_action}
   * @param hasClient       {@code c_ssid_client}: the client is listed for the regime (read only when needed)
   * @param coversDistrict  {@code c_ssid_org}: the admin district is covered by the regime's org units
   */
  public static void check(BigDecimal regime, RegimeFacts facts, Supplier<Prior> prior, String action,
      String clientNumber, BooleanSupplier hasClient, BooleanSupplier coversDistrict, List<RuleViolation> out) {
    if (facts == null) {
      out.add(RuleViolation.error("results.web.usr.database.record.regimeNRF"));
      return;
    }
    if (!"APP".equals(facts.statusCode())) out.add(RuleViolation.error("results.web.usr.database.record.regimeAPP"));
    boolean changed = changed(prior.get(), regime, action);
    if (facts.notCurrent() && changed) out.add(RuleViolation.error("results.web.usr.database.record.regimeExpired"));
    if (clientNumber != null && !clientNumber.isEmpty() && changed && facts.clients() > 0
        && !hasClient.getAsBoolean()) {
      out.add(RuleViolation.error("results.web.usr.database.record.regimeClient"));
    }
    if (!coversDistrict.getAsBoolean()) {
      out.add(RuleViolation.error("results.web.usr.database.record.regimeDistrict"));
    }
  }
}
