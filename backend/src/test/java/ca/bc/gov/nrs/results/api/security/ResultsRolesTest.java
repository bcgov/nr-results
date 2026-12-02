package ca.bc.gov.nrs.results.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Legacy ResultsUser role model: hierarchy SA > AP > PR > DE > UP > RP > VO, project roles apart. */
class ResultsRolesTest {

  @Test
  void hierarchyMatchesLegacyHasAuthority() {
    // ResultsUser.hasAuthority(RESULTS_UPDATE) is true for SA, AP, PR, DE and UP.
    for (String r : List.of(ResultsRoles.SYSTEM_ADMIN, ResultsRoles.APPROVAL, ResultsRoles.PREVIEW,
        ResultsRoles.DECLARATION, ResultsRoles.UPDATE)) {
      assertThat(ResultsRoles.hasAuthority(r, ResultsRoles.UPDATE)).as(r).isTrue();
    }
    assertThat(ResultsRoles.hasAuthority(ResultsRoles.REPORTING, ResultsRoles.UPDATE)).isFalse();
    assertThat(ResultsRoles.hasAuthority(ResultsRoles.VIEW_ONLY, ResultsRoles.UPDATE)).isFalse();
    // PREVIEW ranks above DECLARATION in legacy.
    assertThat(ResultsRoles.hasAuthority(ResultsRoles.PREVIEW, ResultsRoles.DECLARATION)).isTrue();
    assertThat(ResultsRoles.hasAuthority(ResultsRoles.DECLARATION, ResultsRoles.PREVIEW)).isFalse();
  }

  @Test
  void projectRolesSitOutsideTheHierarchy() {
    assertThat(ResultsRoles.hasAuthority(ResultsRoles.PROJECT_UPDATE, ResultsRoles.VIEW_ONLY)).isFalse();
    assertThat(ResultsRoles.hasAuthority(ResultsRoles.SYSTEM_ADMIN, ResultsRoles.PROJECT_UPDATE)).isFalse();
    assertThat(ResultsRoles.highest(List.of(ResultsRoles.PROJECT_UPDATE))).isNull();
  }

  @Test
  void highestPicksTheTopRankedRole() {
    assertThat(ResultsRoles.highest(List.of(ResultsRoles.VIEW_ONLY, ResultsRoles.DECLARATION,
        ResultsRoles.PROJECT_VIEW))).isEqualTo(ResultsRoles.DECLARATION);
  }

  @Test
  void converterGrantsHighestRoleAndEverythingBelowPlusProjectRoles() {
    Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").issuedAt(Instant.now())
        .claim("client_roles", List.of("RESULTS_DECLARATION_DISTRICT-DCK",
            "RESULTS_VIEW_ONLY", "RESULTS_PROJECT_VIEW", "FAM:EXPIRES:2030-01-01:RESULTS_APPROVAL"))
        .build();
    List<String> auths = new ResultsAuthoritiesConverter().convert(jwt).stream()
        .map(GrantedAuthority::getAuthority).toList();
    assertThat(auths).containsExactly("ROLE_RESULTS_DECLARATION", "ROLE_RESULTS_UPDATE",
        "ROLE_RESULTS_REPORTING", "ROLE_RESULTS_VIEW_ONLY", "ROLE_RESULTS_PROJECT_VIEW");
  }

  @Test
  void validatorRequiresARecognisedRole() {
    Jwt none = Jwt.withTokenValue("t").header("alg", "none").claim("client_roles", List.of("FSPTS_REVIEWER")).build();
    Jwt some = Jwt.withTokenValue("t").header("alg", "none").claim("client_roles", List.of("RESULTS_PROJECT_VIEW")).build();
    assertThat(new ResultsRoleValidator().validate(none).hasErrors()).isTrue();
    assertThat(new ResultsRoleValidator().validate(some).hasErrors()).isFalse();
  }
}
