package ca.bc.gov.nrs.results.api.opening.write;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;

/**
 * Legacy optimistic locking outcome: {@code UPDATE/DELETE ... WHERE pk = :pk
 * AND revision_count = :rc}, and a row count other than 1 is "record modified".
 *
 * <p>Register R7 (Fix): legacy often appended the message to
 * {@code P_ERROR_MESSAGE} and carried on, and some callers ignored it, so a
 * stale save committed as a no-op. Here a mismatch always throws, which rolls
 * the whole {@code @Transactional} write back and returns 422 with the legacy
 * text. Never catch it to continue.
 */
public final class RevisionCheck {

  /** "Another user has modified this data, please reload data before making changes." */
  public static final String MODIFIED2 = "results.web.usr.database.record.modified2";

  /** Same text plus "(Table {2} Package/procedure {0},{1})"; used where legacy named the routine. */
  public static final String MODIFIED = "results.web.usr.database.record.modified";

  private RevisionCheck() {}

  /** The plain legacy key ({@code record.modified2}), the default for every locked write. */
  public static RuleViolation modified2() {
    return RuleViolation.error(MODIFIED2);
  }

  /**
   * The keyed variant legacy raised from some routines, e.g.
   * {@code modified("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING")} for
   * {@code results.web.usr.database.record.modified:RESULTS_OPENING,UPDATE_AUDIT_INFO,OPENING;}.
   */
  public static RuleViolation modified(String pkg, String proc, String table) {
    return RuleViolation.error(MODIFIED, pkg, proc, table);
  }

  /** Throws {@link #modified2()} unless exactly one row was written ({@code SQL%ROWCOUNT != 1}). */
  public static void requireOneRow(int rows) {
    requireOneRow(rows, modified2());
  }

  /** Throws {@code onConflict} unless exactly one row was written. */
  public static void requireOneRow(int rows, RuleViolation onConflict) {
    if (rows != 1) throw new BusinessRuleException(onConflict);
  }
}
