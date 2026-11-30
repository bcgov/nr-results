package ca.bc.gov.nrs.results.api.security;

import java.util.Objects;
import java.util.Set;

/**
 * Legacy RESULTS opening access rules, ported as pure functions over
 * pre-loaded facts so they can be unit-tested rule by rule. The facts are
 * loaded from the tables by {@code OpeningAccessDao}.
 *
 * <p>Two different legacy rules exist and both are kept, because they were
 * not equivalent:
 * <ul>
 *   <li>{@link #canUpdate} — PL/SQL {@code RESULTS_OPENING.USER_CAN_UPDATE_OPENING}:
 *       the <b>write fence</b> ("update" includes delete). It does not check the
 *       role level. Spec: docs/legacy/plsql-catalog.md (RESULTS_OPENING).</li>
 *   <li>{@link #editEnabled} — Java {@code BaseButtonManager.getOpeningSecurity}:
 *       decided whether Save/Update buttons were enabled on the opening
 *       screens. Spec: docs/legacy/business-rules-java.md §2.3.</li>
 * </ul>
 * A write is allowed only when the role gate, {@link #canUpdate} and the
 * screen's status locks all pass. {@link #editEnabled} drives UI flags only:
 * legacy's rule 7 enables a licensee whose client doesn't match, relying on
 * the PL/SQL fence, which {@link #canUpdate} now provides.
 */
public final class OpeningAccessRules {

  /**
   * Opening categories BCeID clients may always edit
   * (BaseButtonManager.bceIDAllowableOpeningCategories, "PTweb#36678").
   */
  public static final Set<String> BCEID_ALLOWABLE_CATEGORIES = Set.of(
      "BLFS", "BLML", "CONT", "EXCLU", "FG", "NDFS", "NDVML", "NREQ",
      "SMPEX", "SMPFS", "SMPML", "SPEX", "P87");

  private OpeningAccessRules() {}

  /**
   * Facts about an opening for the write fence.
   *
   * @param adminDistrictNo   OPENING.ADMIN_DISTRICT_NO (null if no opening row)
   * @param viewableCategory  the OPEN_VIEWABLE_CATEGORY query matched (count &lt;&gt; 0)
   * @param clientOwnsFile    the {@code cur_file} query matched for the user's client
   * @param bctsOrgUnitNo     RESULTS_GET_BCTS_ORG_UNIT_NO(opening) (null on none/many)
   * @param userIsRegionOrHq  the {@code cur_org} query matched: user org is the
   *                          rollup region of the district, or is an HQ org unit
   */
  public record UpdateFacts(
      Long adminDistrictNo,
      boolean viewableCategory,
      boolean clientOwnsFile,
      Long bctsOrgUnitNo,
      boolean userIsRegionOrHq) {}

  /** RESULTS_OPENING.USER_CAN_UPDATE_OPENING, steps 1–7, in legacy order. */
  public static boolean canUpdate(UserContext user, UpdateFacts f) {
    boolean userIsBcts = user.ministry() && user.hasClient();
    // 3. Viewable category: anyone may update.
    if (f.viewableCategory()) return true;
    // 4. BCTS (ministry acting for a client).
    if (userIsBcts) {
      if (f.clientOwnsFile()) return true;
      if (user.orgUnitNo() != null) {
        return Objects.equals(user.orgUnitNo(), f.bctsOrgUnitNo());
      }
      return false;
    }
    // 5. Ministry.
    if (user.ministry()) {
      if (user.orgUnitNo() != null && Objects.equals(user.orgUnitNo(), f.adminDistrictNo())) return true;
      return f.userIsRegionOrHq();
    }
    // 6. Client.
    if (user.hasClient()) return f.clientOwnsFile();
    // 7.
    return false;
  }

  /**
   * Facts for the button-enable rule.
   *
   * @param openingId           blank for a new opening
   * @param openingClientNumber the opening's client ("" if none)
   * @param openingOrgUnitNo    the opening's org unit
   * @param licenceNumber       the opening's licence number ("" if none)
   * @param openingRollupOrgNo  SIL_GET_USER_ORG_ROLLUP(openingOrgUnitNo): only needed for region users
   * @param bctsOrgUnitNo       RESULTS_GET_BCTS_ORG_UNIT_NO(openingId): only needed for TSO users
   * @param openingCategory     RESULTS_GET_OPEN_CATEGORY(openingId)
   */
  public record EditFacts(
      String openingId,
      String openingClientNumber,
      Long openingOrgUnitNo,
      String licenceNumber,
      Long openingRollupOrgNo,
      Long bctsOrgUnitNo,
      String openingCategory) {}

  /** BaseButtonManager.getOpeningSecurity, line for line. */
  public static boolean editEnabled(UserContext user, EditFacts f) {
    boolean asBctsClientUser = user.bctsAsClient();
    boolean asBctsTsoUser = user.bctsTso();

    // 1. Opening with no client: ministry (not BCTS-as-client) may edit.
    if (isBlank(f.openingClientNumber()) && user.ministry() && !asBctsClientUser) return true;

    // 2. User's client matches the opening's client (case-insensitive).
    if (user.clientNumber().equalsIgnoreCase(nz(f.openingClientNumber()))) return true;

    boolean result = true;
    if (user.ministry() && !asBctsClientUser) {
      // 3. Org unit must match unless HQ; a region user may edit its districts' openings.
      if (!Objects.equals(user.orgUnitNo(), f.openingOrgUnitNo())
          && !"H".equalsIgnoreCase(user.orgLevel())) {
        if ("R".equalsIgnoreCase(user.orgLevel())) {
          if (!Objects.equals(user.orgUnitNo(), f.openingRollupOrgNo())) result = false;
        } else {
          result = false;
        }
      }
      // 4. BCTS TSO: must match the opening's BCTS org unit (overrides 3).
      if (asBctsTsoUser && !isBlank(f.openingId()) && user.orgUnitNo() != null) {
        result = f.bctsOrgUnitNo() != null && Objects.equals(user.orgUnitNo(), f.bctsOrgUnitNo());
      }
    }

    if (!result && !isBlank(f.openingId())) {
      // 5. No licence: enabled.
      if (isBlank(f.licenceNumber())) return true;
      // 6. Always-allowed categories.
      return f.openingCategory() != null
          && BCEID_ALLOWABLE_CATEGORIES.contains(f.openingCategory().toUpperCase());
    }
    // 7. Everything else, including a licensee whose client doesn't match.
    return result;
  }

  private static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
