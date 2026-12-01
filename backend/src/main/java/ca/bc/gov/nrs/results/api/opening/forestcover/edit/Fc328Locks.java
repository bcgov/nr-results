package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import java.util.Set;

/**
 * Status locks of RESULTS328. The edit screen itself enabled Save on security alone
 * ({@code Results321OpenForestCovEditForm.getSaveEnabled}); the status rules sat on the ways in, which the server
 * now enforces on load (Save off) and on Save (refused):
 *
 * <ul>
 *   <li>Edit (existing forest cover): the RESULTS321 Edit link, {@code Results321OpenForestCovForm.getSaveFCEnabled}
 *       - off for AMG and RET openings.</li>
 *   <li>New Forest Cover: RESULTS320 {@code getFCNewEnabled} - off for AMG, AMD, DFT and SUB (RESULTS-128), and for
 *       a category starting with "FT" without a disturbance (DN activity).</li>
 * </ul>
 */
final class Fc328Locks {

  static final Set<String> EDIT_LOCKED = Set.of("AMG", "RET");
  static final Set<String> NEW_LOCKED = Set.of("AMG", "AMD", "DFT", "SUB");

  private Fc328Locks() {}

  static boolean locked(boolean newForestCover, String status, String category, boolean disturbanceExists) {
    String st = status == null ? "" : status.trim();
    if (!newForestCover) return EDIT_LOCKED.contains(st);
    if (NEW_LOCKED.contains(st)) return true;
    return category != null && category.startsWith("FT") && !disturbanceExists;
  }

  /** {@code displayExhibitASpatial}: {@code category.indexOf('WL') == category.length - 2}. */
  static boolean exhibitAApplies(String category) {
    return category != null && category.length() >= 2 && category.endsWith("WL");
  }
}
