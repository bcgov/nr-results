package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The audit events around activity writes, with the exact legacy action codes and descriptions:
 * <ul>
 *   <li>{@link #setupAudit}: {@code RESULTS_ATU.setup_audit} (V9.00850 2806-2818).</li>
 *   <li>{@link #updateEventIfUpdatable}: what 316 SAVE / REMOVE and 317 SAVE / REMOVE did first
 *       ({@code reset_all; auditing 'N'; IF opening_can_be_updated(status) THEN insert_audit_event(UPD)}), so ATU
 *       DML is audited only for APP / AMD / SUB / AMG / FG openings.</li>
 *   <li>{@link #deleteEvent}: the DEL event 315 / 316 / 317 inserted <b>after</b> {@code RESULTS_ATU.remove}
 *       ({@code preserve_audit_settings; reset_all; auditing 'Y'; insert_audit_event(DEL, NULL status)}).</li>
 * </ul>
 * 531 COPY created no event (legacy wrote details only into whatever event the session still held); the caller
 * decides, see docs/activities.md.
 */
@Component
public class AtuAudit {

  public static final String UPD = "UPD";
  public static final String DEL = "DEL";
  public static final String UPD_DESCRIPTION = "Opening/related details were modified.";
  /** {@code RESULTS_OPENING.OPENING_CAN_BE_UPDATED}. */
  static final Set<String> UPDATABLE = Set.of("APP", "AMD", "SUB", "AMG", "FG");

  private final AuditService audit;

  public AtuAudit(AuditService audit) {
    this.audit = audit;
  }

  /** {@code RESULTS_ATU.setup_audit(opening, status, user)}: UPD "Opening/related details were modified.". */
  public AuditContext setupAudit(long openingId, String openingStatusCode, String userId) {
    return audit.startEvent(AuditEventRequest.forOpening(openingId, UPD, UPD_DESCRIPTION, userId)
        .withOpeningStatus(openingStatusCode));
  }

  /**
   * Auditing off, then the UPD event only for an updatable status (316/317 SAVE and REMOVE).
   *
   * @return the event, or null when the status does not audit
   */
  public AuditContext updateEventIfUpdatable(long openingId, String openingStatusCode, String userId) {
    audit.stop();
    if (openingStatusCode == null || !UPDATABLE.contains(openingStatusCode)) return null;
    return setupAudit(openingId, openingStatusCode, userId);
  }

  /**
   * The DEL event after a remove: {@code 'Deleting Activity: Activity ID=<id>; Activity Base = <base> '} (trailing
   * space kept); the status is looked up from OPENING (legacy passed NULL).
   */
  public AuditContext deleteEvent(long openingId, long atuId, String silvBaseCode, String userId) {
    audit.stop();
    return audit.startEvent(AuditEventRequest.forOpening(openingId, DEL, deleteDescription(atuId, silvBaseCode), userId));
  }

  static String deleteDescription(long atuId, String silvBaseCode) {
    return "Deleting Activity: Activity ID=" + atuId + "; Activity Base = " + (silvBaseCode == null ? "" : silvBaseCode)
        + " ";
  }
}
