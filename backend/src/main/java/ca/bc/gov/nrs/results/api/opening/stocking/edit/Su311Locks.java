package ca.bc.gov.nrs.results.api.opening.stocking.edit;

/**
 * RESULTS311 field and button enablement ({@code Results311FieldManager} over
 * {@code StockingStandardsAmndFieldManager}; {@code Results311ButtonManager} over
 * {@code StockingStandardButtonManager}; docs/legacy/business-rules-java.md §4.4). The UI applies the same rules
 * (frontend {@code su311Rules.ts}); the server enforces them (register S9): a value posted for a disabled field is
 * replaced by the stored one (legacy never posted disabled inputs, so the session value stayed), and a write
 * behind a disabled button is refused.
 *
 * <p>The role, opening-security and status parts of the button rules are the controller gate, the write fence
 * ({@code OpeningWriteSupport.begin}) and the APP check ({@code RESULTS_311_APP_VAR.MAINLINE}).
 */
public final class Su311Locks {

  private Su311Locks() {}

  /**
   * The declared dates of the SU's RG, FG and NR milestones ({@code derive_stocking_standard_info}); all blank for
   * an SU being added ({@code clearDeclareDatesForAddSU}).
   */
  public record Declared(String regen, String freeGrow, String noRegen) {
    static final Declared NONE = new Declared("", "", "");

    boolean rg() {
      return has(regen);
    }

    boolean fg() {
      return has(freeGrow);
    }

    boolean nr() {
      return has(noRegen);
    }
  }

  /**
   * {@code Results311FieldManager.getEnableChildPanels} (:38-45): off for MIN when the header's
   * {@code p_new_standards_regime_id} is blank. RESULTS_311_APP_VAR.GET never sets that header value (only the
   * save bean's), so in practice it is "mode is not MIN". Drives SU and Max Soil Disturbance.
   */
  public static boolean childPanels(Su311Mode mode) {
    return mode != Su311Mode.MIN;
  }

  /** Standards ID: SPA or MIN only (:75-83), and no FG declared date ({@code StockingStandardsAmndFieldManager}:108-116). */
  public static boolean standardsRegimeId(Su311Mode mode, Declared d) {
    return (mode == Su311Mode.SPA || mode == Su311Mode.MIN) && !d.fg();
  }

  /** Regen / No Regen radio buttons: no RG, NR or FG declared date (:45-55). */
  public static boolean offsetRadios(Su311Mode mode, Declared d) {
    return childPanels(mode) && !(d.rg() || d.nr() || d.fg());
  }

  /** Regen Delay: no RG or NR declared date (:58-67). */
  public static boolean regenOffset(Su311Mode mode, Declared d) {
    return childPanels(mode) && !(d.rg() || d.nr());
  }

  /** Free Growing Early / Late: no NR or FG declared date (:81-90). */
  public static boolean regenEarlyLate(Su311Mode mode, Declared d) {
    return childPanels(mode) && !(d.nr() || d.fg());
  }

  /** No Regen Early / Late: no RG, NR or FG declared date (:94-104). */
  public static boolean noRegenEarlyLate(Su311Mode mode, Declared d) {
    return childPanels(mode) && !(d.rg() || d.nr() || d.fg());
  }

  /**
   * {@code isAddSUButtonsEnabled} (StockingStandardButtonManager:159-178): spatial not required and the mode is
   * COR, AMD or SPA (AMD never reaches 311).
   */
  public static boolean addSu(Su311Mode mode, boolean spatialRequired) {
    return !spatialRequired && (mode == Su311Mode.COR || mode == Su311Mode.SPA);
  }

  /** {@code isDeleteSUButtonsEnabled} (:208-233): as Add, for a saved SU. */
  public static boolean deleteSu(Su311Mode mode, boolean spatialRequired) {
    return addSu(mode, spatialRequired);
  }

  /**
   * {@code isSaveChildButtonsEnabled} / {@code isSaveLayerChildButtonsEnabled} (:71-131): layer and species
   * edits and Delete Layer / Convert, for a saved SU, not in MIN.
   */
  public static boolean saveChild(Su311Mode mode) {
    return mode != Su311Mode.MIN;
  }

  static boolean has(String s) {
    return s != null && !s.trim().isEmpty();
  }
}
