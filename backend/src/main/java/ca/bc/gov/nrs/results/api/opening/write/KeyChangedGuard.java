package ca.bc.gov.nrs.results.api.opening.write;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import java.util.List;

/**
 * Legacy {@code ResultsAction.performKeyChangedTest} (ResultsAction.java:207-277),
 * run before every opening Save/Delete/Retire/Submit-like action: if the
 * tombstone criteria on screen differ from the keys the data was loaded with,
 * the action is refused with {@code results.web.error.user.keychanged}
 * ("Opening criteria has changed. Please reselect data.").
 *
 * <p>Register R16 (Fix): legacy compared the client number and opening part 1
 * with themselves (ResultsAction.java:250, 254), so changes to them were never
 * detected. All 13 keys are compared here. Values are compared exactly as
 * posted (legacy compared raw form values: no formatting on Save).
 *
 * <p>Stateless form: the request states the opening it loaded, the loaded
 * keys and the current criteria ({@link TombstoneKeyCheck}). A missing check,
 * or one for another opening than the URL's, is also "key changed".
 */
public final class KeyChangedGuard {

  public static final String KEY_CHANGED = "results.web.error.user.keychanged";

  /** Some screens (515, 205) used the generic text "Key fields have changed. Please reselect data.". */
  public static final String KEY_CHANGED_GENERIC = "results.web.error.user.keychanged.generic";

  private KeyChangedGuard() {}

  /** Throws {@code results.web.error.user.keychanged} unless the keys are unchanged for {@code openingId}. */
  public static void assertUnchanged(long openingId, TombstoneKeyCheck check) {
    if (changed(openingId, check)) {
      throw new BusinessRuleException(RuleViolation.error(KEY_CHANGED));
    }
  }

  /** True when the action must be refused. */
  public static boolean changed(long openingId, TombstoneKeyCheck check) {
    if (check == null || check.openingId() == null || check.openingId() != openingId) return true;
    TombstoneKeys loaded = check.loaded() == null ? TombstoneKeys.EMPTY : check.loaded();
    TombstoneKeys current = check.current() == null ? TombstoneKeys.EMPTY : check.current();
    if (!Long.toString(openingId).equals(loaded.openingId())) return true;
    List<String> a = loaded.inKeyChangedOrder();
    List<String> b = current.inKeyChangedOrder();
    for (int i = 0; i < a.size(); i++) {
      if (!a.get(i).equals(b.get(i))) return true;
    }
    return false;
  }
}
