package ca.bc.gov.nrs.results.api.codes;

/**
 * One row of a legacy code list: the 4-column cursor every
 * RESULTS_CODE_LISTS / SIL_CODE_LISTS_V002 procedure returned. Dates are the
 * legacy strings ({@code YYYY-MM-DD}, or the literal placeholders the
 * procedures used such as {@code 1900-01-01} / {@code 9999-12-31}).
 */
public record CodeEntry(String code, String description, String effectiveDate, String expiryDate) {}
