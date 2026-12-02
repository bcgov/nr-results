package ca.bc.gov.nrs.results.api.batch;

/**
 * The five lists of the legacy notification batch ({@code RESULTS_601_BATCH_SCRIPT} cursors, in the order
 * {@code batch/EmailByDistrict}'s constructor grouped them). Spec: docs/legacy/business-rules-java.md "B2", "B3".
 *
 * <p>{@code label} is the legacy per-item first line prefix and {@code placeholder} the
 * {@code resultsEmailTemplate} slot; the submitted amendments go to {@code batchDistrictAmendSubmitEmail}.
 */
public enum Batch601ItemType {
  /** Cursor 1 {@code P_O_RESULTS}: overdue opening amalgamations ({@code OPENING_ID}). */
  OPENING("Opening Id: ", "OPENING_ITEMS"),
  /** Cursor 2 {@code P_SSUA_RESULTS}: overdue amendments ({@code STOCKING_STANDARD_UNIT_ID}). */
  AMENDMENT("STOCKING STANDARD UNIT ID: ", "AMENDMENT_ITEMS"),
  /** Cursor 3 {@code P_SRA_RESULTS}: overdue FRPA s.108 applications ({@code SILV_RELIEF_APPLICATION_ID}). */
  FRPA("SILV RELIEF APPLICATION ID: ", "FRPA_ITEMS"),
  /** Cursor 4 {@code P_SREG_RESULTS}: overdue standards proposals ({@code STANDARDS_REGIME_ID}). */
  REGIME("STANDARD REGIME ID: ", "STANDARD_REGIME_ITEMS"),
  /** Cursor 5 {@code P_SA_RESULTS}: amendments submitted in the last 24 hours ({@code OPENING_ID}). */
  SUBMITTED_AMENDMENTS("Opening ID: ", "SUBMITTED_AMENDMENTS");

  private final String label;
  private final String placeholder;

  Batch601ItemType(String label, String placeholder) {
    this.label = label;
    this.placeholder = placeholder;
  }

  public String label() {
    return label;
  }

  public String placeholder() {
    return placeholder;
  }

  public boolean overdue() {
    return this != SUBMITTED_AMENDMENTS;
  }
}
