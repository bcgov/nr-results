package ca.bc.gov.nrs.results.api.geometry;

/**
 * The three geometry tables with a legacy geometry audit trigger (docs/legacy/plsql-catalog.md "Audit triggers",
 * BEFORE-row geometry audits): table, key column and the trigger's business identifier.
 * {@code FOREST_COVER_GEOMETRY}, {@code STOCKING_STANDARD_AMD_GEOMETRY} and the archive geometry tables have no
 * audit trigger (only the {@code *_BR_IU_TRG} validate-and-fix triggers), so they are not here.
 */
public enum GeoTable {

  /** {@code RESULTS_OG_AR_IUD_TRG} (V11.00192): {@code 'Opening Id: ' || TO_CHAR(:NEW/:OLD.opening_id)}. */
  OPENING_GEOMETRY("opening_id", "Opening Id: ", false),
  /** {@code RESULTS_ATUG_AR_IUD_TRG} (V11.00186): {@code 'ATU Id: ' || TO_CHAR(:NEW/:OLD.atu_id)}. */
  ACTIVITY_TREATMENT_GEOMETRY("activity_treatment_unit_id", "ATU Id: ", false),
  /**
   * {@code RESULTS_SSG_AR_IUD_TRG} (V11.00213): {@code 'SU Id: ' || TO_CHAR(:NEW.ssu_id)}, {@code :NEW} even when
   * deleting, so a delete records {@code 'SU Id: '} with no id (legacy defect, kept like the other audit quirks).
   */
  STOCKING_STANDARD_GEOMETRY("stocking_standard_unit_id", "SU Id: ", true);

  private final String keyColumn;
  private final String identifierPrefix;
  private final boolean newKeyOnDelete;

  GeoTable(String keyColumn, String identifierPrefix, boolean newKeyOnDelete) {
    this.keyColumn = keyColumn;
    this.identifierPrefix = identifierPrefix;
    this.newKeyOnDelete = newKeyOnDelete;
  }

  /** {@code the.<table>}. */
  public String qualified() {
    return "the." + name().toLowerCase(java.util.Locale.ROOT);
  }

  public String keyColumn() {
    return keyColumn;
  }

  /** The trigger's business identifier for a row change ({@code op} I, U or D). */
  String identifier(String op, long key) {
    if ("D".equals(op) && newKeyOnDelete) return identifierPrefix;
    return identifierPrefix + key;
  }
}
