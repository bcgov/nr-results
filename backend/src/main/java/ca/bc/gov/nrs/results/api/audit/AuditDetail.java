package ca.bc.gov.nrs.results.api.audit;

/** One RESULTS_AUDIT_DETAIL row to write. */
public record AuditDetail(
    String tableName, String columnName, String businessIdentifier, String oldValue, String newValue) {}
