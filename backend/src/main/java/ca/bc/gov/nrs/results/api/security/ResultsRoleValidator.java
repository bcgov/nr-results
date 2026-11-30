package ca.bc.gov.nrs.results.api.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Rejects tokens that carry no RESULTS role (legacy: "there are no RESULTS
 * roles associated with user"). Roles are read with {@link FamRoles#fromJwt}
 * and may carry FAM scope suffixes; see {@link ResultsRoles}.
 */
public class ResultsRoleValidator implements OAuth2TokenValidator<Jwt> {

  private static final OAuth2Error MISSING_ROLE = new OAuth2Error(
      "insufficient_scope", "Token does not carry a RESULTS role", null);

  @Override
  public OAuth2TokenValidatorResult validate(Jwt jwt) {
    for (String role : FamRoles.fromJwt(jwt)) {
      if (ResultsRoles.canonicalRoleFor(role) != null) {
        return OAuth2TokenValidatorResult.success();
      }
    }
    return OAuth2TokenValidatorResult.failure(MISSING_ROLE);
  }
}
