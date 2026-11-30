package ca.bc.gov.nrs.results.api.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Maps the token's FAM roles to Spring Security authorities, reproducing the
 * legacy RESULTS role model ({@link ResultsRoles}).
 *
 * <ul>
 *   <li>The user's highest main role, plus every main role below it, is
 *       granted as {@code ROLE_<NAME>}. That makes {@code hasRole('RESULTS_UPDATE')}
 *       behave exactly like legacy {@code hasAuthority(RESULTS_UPDATE)}: true
 *       for SA, AP, PR, DE and UP.</li>
 *   <li>Project roles held are granted as themselves; they never imply, and
 *       are never implied by, a main role.</li>
 * </ul>
 *
 * Client / district scoping of a grant is not an authority: it is applied per
 * record by {@code ResultsAccessGuard} using {@code RequestUtil}.
 */
public class ResultsAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

  private static final String AUTHORITY_PREFIX = "ROLE_";

  @Override
  public Collection<GrantedAuthority> convert(Jwt jwt) {
    Set<String> canonical = new LinkedHashSet<>();
    for (String role : FamRoles.fromJwt(jwt)) {
      String c = ResultsRoles.canonicalRoleFor(role);
      if (c != null) canonical.add(c);
    }
    List<GrantedAuthority> out = new ArrayList<>();
    String highest = ResultsRoles.highest(canonical);
    if (highest != null) {
      List<String> h = ResultsRoles.HIERARCHY;
      for (String implied : h.subList(h.indexOf(highest), h.size())) {
        out.add(new SimpleGrantedAuthority(AUTHORITY_PREFIX + implied));
      }
    }
    for (String project : List.of(ResultsRoles.PROJECT_UPDATE, ResultsRoles.PROJECT_VIEW)) {
      if (canonical.contains(project)) out.add(new SimpleGrantedAuthority(AUTHORITY_PREFIX + project));
    }
    return out;
  }
}
