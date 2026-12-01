package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.security.OpeningAccessDao;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Legacy {@code security/ResultsSecurityManager} (docs/legacy/esf-submissions.md §12): the pre-parse role check
 * (§12.3), the submitting client (§12.4, register S1) and the per-opening check (§12.5) with
 * {@code RESULTS_OPENING.USER_CAN_UPDATE_OPENING} through the existing write fence
 * ({@link OpeningAccessRules#canUpdate}, {@link OpeningAccessDao}).
 *
 * <h2>Roles (open question: WebADE preference values)</h2>
 * Legacy read the role lists from the WebADE preferences {@code submitter-role}, {@code declarer-role} and
 * {@code admin-role} (values not in any repo). As §12.2 suggests, and as the RESULTS hierarchy reads elsewhere
 * (a role implies the roles below it), the defaults are: submitter = RESULTS_UPDATE and above, declarer =
 * RESULTS_DECLARATION and above, admin = RESULTS_SYSTEM_ADMIN; each is configurable
 * ({@code results.xml.roles.submitter|declarer|admin}, comma separated).
 *
 * <h2>Organisations</h2>
 * A FAM grant scoped to a district or region is a WebADE OrgUnit organisation, one scoped to a forest client a
 * ForestClient organisation; "the role is held for org X" means a grant with that role whose scope value is X.
 * Legacy also accepted roles "not secured by organization" for any org; a FAM grant without scope is <b>not</b>
 * treated that way (it would bypass USER_CAN_UPDATE_OPENING for every opening; the online fence does not allow it
 * either), except for the any-org checks (pre-parse, admin, P87). Recorded as an open question.
 */
@Component
public class XmlSecurity {

  /** HQ org unit legacy checked by code (§12.5 rule 2). */
  static final String HQ = "HIS";
  static final String NO_OPENING_ID = "Cannot process security without an Opening Id";
  static final String ERROR_ROLES = "error-security-roles";
  static final String ERROR_UPDATE = "error-security-milestones";

  private final Set<String> submitterRoles;
  private final Set<String> declarerRoles;
  private final Set<String> adminRoles;
  private final XmlSecurityDao dao;
  private final OpeningAccessDao access;

  public XmlSecurity(XmlSecurityDao dao, OpeningAccessDao access,
      @Value("${results.xml.roles.submitter:RESULTS_SYSTEM_ADMIN,RESULTS_APPROVAL,RESULTS_PREVIEW,"
          + "RESULTS_DECLARATION,RESULTS_UPDATE}") String submitter,
      @Value("${results.xml.roles.declarer:RESULTS_SYSTEM_ADMIN,RESULTS_APPROVAL,RESULTS_PREVIEW,"
          + "RESULTS_DECLARATION}") String declarer,
      @Value("${results.xml.roles.admin:RESULTS_SYSTEM_ADMIN}") String admin) {
    this.dao = dao;
    this.access = access;
    this.submitterRoles = roles(submitter);
    this.declarerRoles = roles(declarer);
    this.adminRoles = roles(admin);
  }

  private static Set<String> roles(String csv) {
    return Arrays.stream(csv == null ? new String[0] : csv.split(","))
        .map(s -> s.trim().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  // ------------------------------------------------------------------ §12.3

  /** {@code checkPreParseSecurity}: a submitter role in any organisation. */
  public boolean preParse(List<XmlGrant> grants) {
    return grants.stream().anyMatch(g -> submitterRoles.contains(g.role()));
  }

  /** Ministry administrator for the read APIs: holds an admin role and no client scope. */
  public boolean isAdmin(List<XmlGrant> grants) {
    return grants.stream().anyMatch(g -> adminRoles.contains(g.role()) && g.client() == null);
  }

  // ------------------------------------------------------------------ §12.4

  /**
   * The submitting client.
   *
   * @param clientNumber resolved client (null: none, a ministry user)
   * @param locnCode     its location
   * @param rejected     S1: the user has clients and the submitted one is not among them
   * @param userClients  the user's clients (for the message)
   */
  public record Client(String clientNumber, String locnCode, boolean rejected, List<String> userClients) {}

  /**
   * {@code handleClient}: the user's client equal to {@code clientCode} (case-insensitive), with the submitted
   * location. Register S1 (fix): legacy silently used the user's first client with location 00 when none matched;
   * that is now a rejection. A user with no client gets none.
   */
  public Client resolveClient(List<XmlGrant> grants, String clientCode, String clientLocationCode) {
    List<String> clients = grants.stream().map(XmlGrant::client).filter(c -> c != null).distinct().toList();
    if (clients.isEmpty()) return new Client(null, null, false, clients);
    for (String c : clients) {
      if (c.equalsIgnoreCase(clientCode)) return new Client(c, clientLocationCode, false, clients);
    }
    return new Client(null, null, true, clients);
  }

  // ------------------------------------------------------------------ §12.5

  /** Inputs of the per-opening check. */
  public record OpeningCheck(
      XmlSubmissionRecord submitter,
      Long openingId,
      boolean hasMilestoneDeclaration,
      String submittedCategoryCode,
      String submittedActionCode) {}

  /**
   * {@code checkSecurity(opening, document, reporter)}: null when allowed, else the message (rolled back by the
   * caller). Database errors are thrown (legacy: recoverable DAOException).
   */
  public XmlMessage checkOpening(OpeningCheck in) {
    if (in.openingId() == null || in.openingId() == 0) {
      return XmlMessage.literal(XmlMessage.Kind.PROCESSING, NO_OPENING_ID);
    }
    long openingId = in.openingId();
    XmlSubmissionRecord s = in.submitter();
    List<XmlGrant> grants = s.grants();
    Set<String> roles = in.hasMilestoneDeclaration() ? declarerRoles : submitterRoles;

    boolean isOk = grants.stream().anyMatch(g -> adminRoles.contains(g.role()));
    if (!isOk) isOk = heldFor(grants, roles, HQ);
    boolean isUpdateOk = isOk;
    if (!isOk) isOk = heldFor(grants, roles, s.districtCode());
    if (!isOk) {
      String region = dao.regionCode(s.districtCode());
      if (region != null) isOk = heldFor(grants, roles, region);
    }
    boolean possibleBctsUser = false;
    if (!isOk) {
      String tso = dao.tsoCode(openingId);
      if (tso != null) {
        isOk = heldFor(grants, roles, tso);
        if (isOk) {
          isUpdateOk = true;
          possibleBctsUser = true;
        }
      }
    }
    if (!isOk && s.submittedClientCode() != null) {
      isOk = heldFor(grants, roles, s.submittedClientCode());
      possibleBctsUser = true;
    }
    if (!isOk || !isUpdateOk) {
      boolean isP87 = "P87".equalsIgnoreCase(in.submittedCategoryCode()) || dao.isP87(openingId);
      if (isP87 && heldForAnyOrgUnit(grants, roles)) {
        isOk = true;
        isUpdateOk = true;
      }
    }
    if (isOk && !isUpdateOk) {
      if ("I".equals(in.submittedActionCode())) {
        isUpdateOk = true;
      } else {
        boolean ministryInd = possibleBctsUser && s.idir();
        UserContext user = new UserContext(s.submittedBy(), s.effectiveRole(), ministryInd, s.userOrgUnitNo(),
            s.userOrgLevel(), s.clientNumber(), s.clientLocnCode());
        isUpdateOk = OpeningAccessRules.canUpdate(user, access.updateFacts(openingId, user));
      }
    }
    if (!isOk) return XmlMessage.literal(XmlMessage.Kind.PROCESSING, ERROR_ROLES);
    if (!isUpdateOk) return XmlMessage.literal(XmlMessage.Kind.PROCESSING, ERROR_UPDATE);
    return null;
  }

  /** {@code userIsInRoleArray(roles, orgCode)} for a specific organisation (scoped grants only, see class doc). */
  static boolean heldFor(List<XmlGrant> grants, Set<String> roles, String orgCode) {
    return grants.stream().anyMatch(g -> roles.contains(g.role()) && g.isFor(orgCode));
  }

  /** {@code userIsInOrgUnitRoleArray}: an unscoped grant, or one for any OrgUnit organisation. */
  static boolean heldForAnyOrgUnit(List<XmlGrant> grants, Set<String> roles) {
    return grants.stream().anyMatch(g -> roles.contains(g.role()) && (g.unscoped() || g.orgUnitScoped()));
  }
}
