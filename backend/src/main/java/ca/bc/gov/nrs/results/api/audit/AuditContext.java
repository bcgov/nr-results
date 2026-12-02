package ca.bc.gov.nrs.results.api.audit;

/**
 * The audit state legacy kept in the session-scoped package {@code RESULTS_GLOBALS},
 * set by {@code RESULTS_AUDIT.INSERT_AUDIT_EVENT}. Here it is bound to the
 * current transaction ({@link AuditService}), so it can never leak to another
 * request on a pooled connection, which was a legacy hazard.
 *
 * @param eventId          RESULTS_AUDIT_EVENT_ID the details belong to
 * @param openingId        g_opening_id
 * @param standardsRegimeId g_standards_regime_id
 * @param amendmentNumber  g_opening_amendment_number
 * @param openingStatus    g_results_audit_status (gates the opening-family tables)
 * @param regimeStatus     g_results_regime_status (gates the regime tables)
 * @param userId           g_update_userid, written as RESULTS_AUDIT_DETAIL.ENTRY_USERID
 */
public record AuditContext(
    long eventId,
    Long openingId,
    Long standardsRegimeId,
    Integer amendmentNumber,
    String openingStatus,
    String regimeStatus,
    String userId) {}
