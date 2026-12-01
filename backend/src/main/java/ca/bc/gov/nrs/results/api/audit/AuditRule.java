package ca.bc.gov.nrs.results.api.audit;

/**
 * One generated audit rule (backend/src/main/resources/audit/trigger-columns.csv,
 * produced by tools/audit-spec/generate.py from the legacy triggers).
 *
 * @param table    audited table
 * @param op       U (update), I (insert) or D (delete)
 * @param column   audited column
 * @param type     Oracle type: NUMBER, VARCHAR2 or DATE
 * @param compare  U: NVL (NVL both sides with {@code sentinel}), DAY (compare
 *                 YYYY-MM-DD text, NVL'd with {@code sentinel}), RAW
 *                 ({@code :NEW != :OLD}, so false when either is NULL).
 *                 I/D: NOT_NULL (write only if the converted {@code sentinel}
 *                 side, OLD or NEW, is not NULL)
 * @param sentinel NUM:n, STR:s, CHR254, DATE:yyyy-mm-dd; or OLD/NEW for NOT_NULL
 * @param oldValue PLAIN, DATE_TRUNC_TIME, TRIM_LONG, or "" (NULL)
 * @param newValue same as oldValue
 * @param trigger  source trigger
 */
public record AuditRule(
    String table, String op, String column, String type, String compare,
    String sentinel, String oldValue, String newValue, String trigger) {}
