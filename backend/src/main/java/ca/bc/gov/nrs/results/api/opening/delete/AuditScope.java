package ca.bc.gov.nrs.results.api.opening.delete;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import org.springframework.stereotype.Component;

/**
 * Legacy {@code RESULTS_GLOBALS.PRESERVE_AUDIT_SETTINGS} / {@code RECOVER_PREV_AUDIT_SETTINGS}, which
 * RESULTS_DELETE_OPENING wraps around each per-SU MIL event (step 11d) so the caller's DEL event is
 * active again afterwards.
 *
 * <p>{@link AuditService} has no public restore yet, so {@link #recover} re-binds the saved context under
 * the same transaction resource key {@link AuditService} uses (the service bean itself, which is not
 * proxied). The cleanup synchronization registered by the first {@code startEvent} still unbinds it when
 * the transaction ends. Replace with {@code AuditService.preserve()/recover()} once the foundation has it.
 */
@Component
public class AuditScope {

  private final AuditService audit;

  public AuditScope(AuditService audit) {
    this.audit = audit;
  }

  /** {@code PRESERVE_AUDIT_SETTINGS}: the active event (null when auditing is off). */
  public AuditContext preserve() {
    return audit.preserve();
  }

  /** {@code RECOVER_PREV_AUDIT_SETTINGS}: makes {@code saved} the active event again (or turns auditing off). */
  public void recover(AuditContext saved) {
    audit.recover(saved);
  }
}
