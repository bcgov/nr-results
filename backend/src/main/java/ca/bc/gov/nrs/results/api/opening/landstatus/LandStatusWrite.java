package ca.bc.gov.nrs.results.api.opening.landstatus;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;

/**
 * What a land-status write did, in place of legacy's {@code IN OUT p_error_message}.
 *
 * <p>Legacy {@code UPDATE_LAND_STATUS} only <em>appended</em> its message and
 * did not undo the update, and each caller treated it differently:
 * {@code RESULTS_PROCESS_XML.PROCESS_FOREST_COVER} logged it as a non-fatal
 * processing error, {@code RESULTS_MILESTONES.DECLARE_SU_FG} discarded it. So
 * the service returns it instead of throwing; the caller decides, e.g.
 * {@link #throwIfError()}.
 *
 * @param outcome what was written
 * @param areas   the calculated areas ({@code null} for {@link Outcome#NO_ROW})
 * @param error   the legacy message when the UPDATE matched 0 rows
 *                ({@code record.modified:RESULTS_LAND_STATUS,UPDATE_LAND_STATUS,OPENING_LAND_STATUS})
 *                or more than one ({@code unexpected:...duplicate land status records exist...});
 *                {@code null} on success
 */
public record LandStatusWrite(Outcome outcome, LandStatusAreas areas, RuleViolation error) {

  public enum Outcome {
    /** CREATE_LAND_STATUS: no row today, one inserted. */
    INSERTED,
    /** A row was updated (see {@link #error} for a 0 / >1 row count). */
    UPDATED,
    /** UPDATE_CURRENT_LAND_STATUS: the opening has no land-status row, nothing written. */
    NO_ROW
  }

  public boolean failed() {
    return error != null;
  }

  /** For callers that must stop on the legacy message (rolls back the transaction). */
  public LandStatusWrite throwIfError() {
    if (error != null) throw new BusinessRuleException(error);
    return this;
  }
}
