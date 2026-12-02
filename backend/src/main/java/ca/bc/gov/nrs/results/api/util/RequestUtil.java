package ca.bc.gov.nrs.results.api.util;

import ca.bc.gov.nrs.results.api.security.FamRoles;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The caller's identity and RESULTS user context, derived from the access token.
 *
 * <p>This reproduces legacy {@code ResultsUser} / {@code SilUser}, whose values
 * were sent to the database with every opening read/write (the "tombstone":
 * {@code P_USERID}, {@code P_USER_IS_MINISTRY_IND}, {@code P_USER_ORG_UNIT_NO},
 * {@code P_USER_CLIENT_NUMBER}, {@code P_USER_CLIENT_LOCN_CODE}); see
 * docs/legacy/business-rules-java.md §2. Legacy took the organization from the
 * user's WebADE selected organization; here it comes from the FAM grant scope.
 */
public final class RequestUtil {

  /** Legacy audit columns (ENTRY_USERID / UPDATE_USERID) are VARCHAR2(30). */
  private static final int LEGACY_AUDIT_USERID_MAX = 30;

  /**
   * Sent by the SPA once a multi-client BCeID user picks an active client.
   * Accepted only when it is one of the token's own client scopes.
   */
  public static final String ACTIVE_ORG_HEADER = "X-RESULTS-Active-Org-Client-Number";

  private RequestUtil() {}

  public static Jwt getCurrentJwt() {
    return (Jwt) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
  }

  /** Short username ({@code idir_username} / {@code bceid_username}), else the token subject. */
  public static String getCurrentUserName() {
    Jwt jwt = getCurrentJwt();
    String username = JwtPrincipalUtil.username(jwt.getClaims());
    return username.isEmpty() ? jwt.getSubject() : username;
  }

  /**
   * {@code IDIR\JSMITH} / {@code BCEID\some.user}: the value legacy wrote to the
   * ENTRY_USERID / UPDATE_USERID audit columns (WebADE user name), truncated to fit.
   */
  public static String getCurrentAuditUserId() {
    try {
      return truncate(JwtPrincipalUtil.auditUserId(getCurrentJwt().getClaims()));
    } catch (RuntimeException ex) {
      return "";
    }
  }

  /** The caller's RESULTS roles (canonical names, scope suffixes removed). */
  public static Set<String> getCanonicalRoles() {
    Set<String> out = new LinkedHashSet<>();
    try {
      for (String group : FamRoles.fromJwt(getCurrentJwt())) {
        String c = ResultsRoles.canonicalRoleFor(group);
        if (c != null) out.add(c);
      }
    } catch (RuntimeException ex) {
      // no authentication: no roles
    }
    return out;
  }

  /**
   * Legacy {@code usersRoleName} / {@code P_USER_ROLE}: the highest main role
   * held, or {@code null} when the user holds only project roles or none.
   */
  public static String getEffectiveRole() {
    return ResultsRoles.highest(getCanonicalRoles());
  }

  /** Legacy {@code hasAuthority(role)} for the current caller. */
  public static boolean hasAuthority(String role) {
    return ResultsRoles.hasAuthority(getEffectiveRole(), role);
  }

  /**
   * The forest client this request acts for (legacy {@code user_client}): the
   * validated active-org header when the user holds that client scope,
   * otherwise their first client scope, otherwise "".
   */
  public static String getCurrentClientNumber() {
    try {
      Set<String> own = new LinkedHashSet<>();
      for (String group : FamRoles.fromJwt(getCurrentJwt())) {
        String client = ResultsRoles.clientNumberFor(group);
        if (client != null) own.add(client);
      }
      if (own.isEmpty()) return "";
      String requested = readActiveOrgHeader();
      return requested != null && own.contains(requested) ? requested : own.iterator().next();
    } catch (RuntimeException ex) {
      return "";
    }
  }

  /** Every forest client the user holds a RESULTS grant for. */
  public static List<String> getClientNumbers() {
    Set<String> own = new LinkedHashSet<>();
    try {
      for (String group : FamRoles.fromJwt(getCurrentJwt())) {
        String client = ResultsRoles.clientNumberFor(group);
        if (client != null) own.add(client);
      }
    } catch (RuntimeException ex) {
      // none
    }
    return List.copyOf(own);
  }

  /**
   * The district (org unit code) the user's grant is scoped to, or "" when the
   * grant carries no district scope. The service layer resolves it to
   * {@code ORG_UNIT_NO} and org level (D/R/H/T) from {@code ORG_UNIT}.
   */
  public static String getCurrentDistrictCode() {
    try {
      for (String group : FamRoles.fromJwt(getCurrentJwt())) {
        String d = ResultsRoles.districtFor(group);
        if (d != null && !d.isBlank()) return d;
      }
    } catch (RuntimeException ex) {
      // none
    }
    return "";
  }

  /**
   * Legacy {@code isMinistryUser}: {@code orgUnits.length > 0 OR clientLocations.length == 0}
   * (ResultsUser.java:162). An IDIR user is ministry; a user with no client
   * scope is ministry; a user acting for a client with no org unit is a licensee.
   * A ministry user who also holds a client scope is legacy's "BCTS-as-client"
   * user, whom RESULTS treats as a licensee for ownership checks.
   */
  public static boolean isMinistryUser() {
    return !getCurrentDistrictCode().isEmpty() || getClientNumbers().isEmpty();
  }

  /** IDIR vs BCeID, from the token's identity provider. */
  public static boolean isIdirUser() {
    try {
      return "IDIR".equals(JwtPrincipalUtil.provider(getCurrentJwt().getClaims()));
    } catch (RuntimeException ex) {
      return false;
    }
  }

  private static String readActiveOrgHeader() {
    try {
      var attrs = RequestContextHolder.getRequestAttributes();
      if (!(attrs instanceof ServletRequestAttributes sra)) return null;
      String raw = sra.getRequest().getHeader(ACTIVE_ORG_HEADER);
      if (raw == null) return null;
      String trimmed = raw.trim();
      return trimmed.matches("\\d{8}") ? trimmed : null;
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static String truncate(String value) {
    if (value == null) return "";
    return value.length() <= LEGACY_AUDIT_USERID_MAX ? value : value.substring(0, LEGACY_AUDIT_USERID_MAX);
  }
}
