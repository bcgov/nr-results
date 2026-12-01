package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.security.FamRoles;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;

/**
 * One RESULTS role grant of the submitter, captured at upload (processing runs later, without a request): the legacy
 * WebADE "role held for an organisation" (docs/legacy/esf-submissions.md §12). District and region scopes are
 * OrgUnit organisations; a forest client scope is a ForestClient organisation.
 *
 * @param role     canonical RESULTS role ({@link ResultsRoles})
 * @param district FAM {@code _DISTRICT-<code>} scope, or null
 * @param region   FAM {@code _REGION-<code>} scope, or null
 * @param client   FAM {@code _FOREST_CLIENT-<number>} scope, or null
 */
public record XmlGrant(String role, String district, String region, String client) {

  /** The grant a token role gives, or null when it is not a RESULTS role. */
  public static XmlGrant of(String tokenRole) {
    String role = ResultsRoles.canonicalRoleFor(tokenRole);
    if (role == null) return null;
    FamRoles.Parsed p = FamRoles.parse(tokenRole);
    return new XmlGrant(role, p.scopeValue(FamRoles.SCOPE_DISTRICT), p.scopeValue(FamRoles.SCOPE_REGION),
        ResultsRoles.clientNumberFor(tokenRole));
  }

  /** Legacy {@code getRolesNotSecuredByOrganization}: a grant with no scope. */
  public boolean unscoped() {
    return district == null && region == null && client == null;
  }

  /** The grant is for an OrgUnit-type organisation (district or region). */
  public boolean orgUnitScoped() {
    return district != null || region != null;
  }

  /** The grant's organisation has this code (org unit code or client number), case-insensitive. */
  public boolean isFor(String orgCode) {
    if (orgCode == null || orgCode.isBlank()) return false;
    return orgCode.equalsIgnoreCase(district) || orgCode.equalsIgnoreCase(region) || orgCode.equalsIgnoreCase(client);
  }
}
