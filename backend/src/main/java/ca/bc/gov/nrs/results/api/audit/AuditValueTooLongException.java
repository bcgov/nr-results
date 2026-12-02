package ca.bc.gov.nrs.results.api.audit;

/**
 * An audited value exceeds RESULTS_AUDIT_DETAIL's 250 characters. Legacy's
 * trigger raised ORA-06502 and the save failed; the same happens here.
 */
public class AuditValueTooLongException extends RuntimeException {
  public AuditValueTooLongException(String table, String column, int length) {
    super("Audited value for " + table + "." + column + " is " + length
        + " characters; the audit trail allows 250.");
  }
}
