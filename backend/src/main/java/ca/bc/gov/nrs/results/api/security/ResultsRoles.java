package ca.bc.gov.nrs.results.api.security;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Canonical RESULTS role names. They mirror the legacy WebADE roles 1:1
 * ({@code ResultsUser.java:38-46} in nr-results; the role→action matrix in
 * {@code database/dml/webade/RESULTS_action_lnk.sql}), so FAM grants use the
 * exact legacy names.
 *
 * <h2>Hierarchy</h2>
 * Legacy {@code ResultsUser.hasAuthority(role)} ranks the seven main roles
 * SA &gt; AP &gt; PR &gt; DE &gt; UP &gt; RP &gt; VO: holding a role implies
 * every role below it (e.g. {@code hasAuthority(RESULTS_UPDATE)} is true for
 * SA, AP, PR, DE and UP). Note that legacy ranks PREVIEW above DECLARATION.
 * The user's single "role name" sent to the database ({@code usersRoleName},
 * {@code P_USER_ROLE}) is the highest one held. {@link #highest} and
 * {@link #hasAuthority} reproduce both.
 *
 * <h2>Project roles</h2>
 * {@link #PROJECT_UPDATE} and {@link #PROJECT_VIEW} sit <em>outside</em> the
 * hierarchy: they never imply a main role and are never implied by one; they
 * gate only the project screens (520/521/525). They are tracked separately.
 *
 * <h2>Scopes (FAM suffixes)</h2>
 * Legacy took the user's organization from WebADE: a ministry org unit or a
 * forest client. In FAM that becomes the grant's scope suffix (see
 * {@link FamRoles}): {@code RESULTS_UPDATE_FOREST_CLIENT-00012345} is a
 * licensee updater for that client; {@code RESULTS_UPDATE_DISTRICT-DCK} is a
 * ministry updater in that district.
 */
public final class ResultsRoles {

  public static final String SYSTEM_ADMIN = "RESULTS_SYSTEM_ADMIN";
  public static final String APPROVAL = "RESULTS_APPROVAL";
  public static final String PREVIEW = "RESULTS_PREVIEW";
  public static final String DECLARATION = "RESULTS_DECLARATION";
  public static final String UPDATE = "RESULTS_UPDATE";
  public static final String REPORTING = "RESULTS_REPORTING";
  public static final String VIEW_ONLY = "RESULTS_VIEW_ONLY";

  public static final String PROJECT_UPDATE = "RESULTS_PROJECT_UPDATE";
  public static final String PROJECT_VIEW = "RESULTS_PROJECT_VIEW";

  /**
   * The ranked main roles, highest first (legacy {@code ResultsUser.java:51-54}).
   * Kept explicit so a reorder elsewhere can't silently change authorization.
   */
  public static final List<String> HIERARCHY = List.of(
      SYSTEM_ADMIN, APPROVAL, PREVIEW, DECLARATION, UPDATE, REPORTING, VIEW_ONLY);

  /** Roles outside the hierarchy. */
  public static final Set<String> PROJECT_ROLES = Set.of(PROJECT_UPDATE, PROJECT_VIEW);

  /** Every recognised role. Longer names first so prefix matching picks the most specific. */
  public static final List<String> ALL = List.of(
      SYSTEM_ADMIN, APPROVAL, PREVIEW, DECLARATION, UPDATE, REPORTING, VIEW_ONLY,
      PROJECT_UPDATE, PROJECT_VIEW);

  private ResultsRoles() {}

  /** Highest main (hierarchy) role among the given canonical roles, or {@code null}. */
  public static String highest(Collection<String> canonicalRoles) {
    if (canonicalRoles == null || canonicalRoles.isEmpty()) return null;
    for (String role : HIERARCHY) {
      if (canonicalRoles.contains(role)) return role;
    }
    return null;
  }

  /**
   * Legacy {@code hasAuthority}: true when {@code effectiveRole} is
   * {@code required} or ranks above it. Project roles are never satisfied
   * through the hierarchy, and a null effective role has no authority.
   */
  public static boolean hasAuthority(String effectiveRole, String required) {
    int have = HIERARCHY.indexOf(effectiveRole);
    int need = HIERARCHY.indexOf(required);
    return have >= 0 && need >= 0 && have <= need;
  }

  /**
   * The canonical role a token role grants, or {@code null}. FAM scope
   * suffixes are removed first; the remaining base must equal a role name.
   * Exact match (not prefix) because {@code RESULTS_UPDATE} is a prefix of
   * nothing else but {@code RESULTS_PROJECT_*} share the {@code RESULTS_}
   * stem, and a loose match could misread one role as another.
   */
  public static String canonicalRoleFor(String tokenRole) {
    String base = FamRoles.parse(tokenRole).baseRole();
    if (base == null) return null;
    return ALL.contains(base) ? base : null;
  }

  /** 8-digit forest client a RESULTS grant is scoped to, or {@code null}. */
  public static String clientNumberFor(String tokenRole) {
    if (canonicalRoleFor(tokenRole) == null) return null;
    String client = FamRoles.parse(tokenRole).scopeValue(FamRoles.SCOPE_FOREST_CLIENT);
    return client != null && client.matches("\\d{8}") ? client : null;
  }

  /**
   * Org unit (district code) a RESULTS grant is scoped to, or {@code null}.
   * Legacy ministry users carried their WebADE org unit; FAM expresses it as
   * the {@code _DISTRICT-<code>} suffix.
   */
  public static String districtFor(String tokenRole) {
    if (canonicalRoleFor(tokenRole) == null) return null;
    return FamRoles.parse(tokenRole).scopeValue(FamRoles.SCOPE_DISTRICT);
  }

  /** Region code a RESULTS grant is scoped to ({@code _REGION-<code>}), or {@code null}. */
  public static String regionFor(String tokenRole) {
    if (canonicalRoleFor(tokenRole) == null) return null;
    return FamRoles.parse(tokenRole).scopeValue(FamRoles.SCOPE_REGION);
  }
}
