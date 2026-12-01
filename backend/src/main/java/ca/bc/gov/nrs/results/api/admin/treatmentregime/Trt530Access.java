package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.Objects;

/**
 * The user checks the treatment regime button managers added to the WebADE action
 * ({@code TreatmentRegimeListButtonManager}, {@code TreatmentRegimeDetailsButtonManager}):
 *
 * <ul>
 *   <li>{@code getIsMinistryUser()} (Save, Update, Delete, Remove; licensees can never edit), and</li>
 *   <li>{@code getUserPermission()} = {@code getIsSystemAdmin() || getHasDistJurisdiction(orgUnitNo)}
 *       (TreatmentRegimeListButtonManager.java:209-216, TreatmentRegimeDetailsButtonManager.java:397-404), where
 *       {@code ResultsAbstractButtonManager.getHasDistJurisdiction} (:108-118) is "same org unit" for a
 *       district-level (D) user and true for every other org level.</li>
 * </ul>
 *
 * <p>Legacy only disabled the buttons (S9); the server enforces the same checks and refuses with
 * {@code results.error.forbidden}, as the other S9 fixes do.
 */
public final class Trt530Access {

  /** "You do not have access to perform this action." (S9 convention). */
  public static final String FORBIDDEN = "results.error.forbidden";

  private Trt530Access() {}

  /** {@code getHasDistJurisdiction(district)}. */
  public static boolean hasDistJurisdiction(UserContext user, Long orgUnitNo) {
    if ("D".equals(user.orgLevel())) return Objects.equals(user.orgUnitNo(), orgUnitNo);
    return true;
  }

  /** {@code getIsMinistryUser() && getUserPermission()}: the regime of {@code orgUnitNo} may be maintained. */
  public static boolean canMaintain(UserContext user, boolean systemAdmin, Long orgUnitNo) {
    return user.ministry() && (systemAdmin || hasDistJurisdiction(user, orgUnitNo));
  }

  /** Server-side fence for every maintenance write. */
  public static void requireMaintain(UserContext user, boolean systemAdmin, Long orgUnitNo) {
    if (!canMaintain(user, systemAdmin, orgUnitNo)) {
      throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    }
  }
}
