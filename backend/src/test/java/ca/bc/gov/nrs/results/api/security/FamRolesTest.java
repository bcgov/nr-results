package ca.bc.gov.nrs.results.api.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins FAM's role-name grammar (ported from {@code CssRoleNaming.parse} in
 * nr-fam) and where the roles are read from on the token.
 */
class FamRolesTest {

  @ParameterizedTest
  @CsvSource({
      "RESULTS_UPDATE_FOREST_CLIENT-00012345, RESULTS_UPDATE, FOREST_CLIENT, 00012345",
      "RESULTS_APPROVAL_DISTRICT-DCC,      RESULTS_APPROVAL, DISTRICT, DCC",
      "RESULTS_VIEW_ONLY_REGION-KOOTENAY_BOUNDARY, RESULTS_VIEW_ONLY, REGION, KOOTENAY_BOUNDARY",
  })
  void parsesOneScope(String name, String base, String type, String value) {
    FamRoles.Parsed parsed = FamRoles.parse(name);

    assertThat(parsed.baseRole()).isEqualTo(base);
    assertThat(parsed.scopes()).containsExactly(new FamRoles.Scope(type, value));
  }

  @Test
  void forestClientIsNotReadAsAClientScopeOnAForestBase() {
    // Splitting on the last underscore would give base RESULTS_UPDATE_FOREST.
    FamRoles.Parsed parsed = FamRoles.parse("RESULTS_UPDATE_FOREST_CLIENT-00012345");

    assertThat(parsed.baseRole()).isEqualTo("RESULTS_UPDATE");
    assertThat(parsed.scopeValue(FamRoles.SCOPE_FOREST_CLIENT)).isEqualTo("00012345");
  }

  @Test
  void parsesChainedScopesInWrittenOrder() {
    FamRoles.Parsed parsed =
        FamRoles.parse("RESULTS_UPDATE_DISTRICT-DCC_FOREST_CLIENT-00012345");

    assertThat(parsed.baseRole()).isEqualTo("RESULTS_UPDATE");
    assertThat(parsed.scopes()).containsExactly(
        new FamRoles.Scope("DISTRICT", "DCC"),
        new FamRoles.Scope("FOREST_CLIENT", "00012345"));
  }

  @ParameterizedTest
  @CsvSource({"RESULTS_SYSTEM_ADMIN", "RESULTS_SYSTEM_ADMIN_DPG", "SOME-ROLE"})
  void leavesUnscopedNamesAlone(String name) {
    FamRoles.Parsed parsed = FamRoles.parse(name);

    assertThat(parsed.baseRole()).isEqualTo(name);
    assertThat(parsed.scopes()).isEmpty();
  }

  @Test
  void canonicalRoleAndScopesComeFromTheParsedName() {
    assertThat(ResultsRoles.canonicalRoleFor("RESULTS_UPDATE_FOREST_CLIENT-00012345"))
        .isEqualTo(ResultsRoles.UPDATE);
    assertThat(ResultsRoles.clientNumberFor("RESULTS_UPDATE_FOREST_CLIENT-00012345"))
        .isEqualTo("00012345");
    assertThat(ResultsRoles.districtFor("RESULTS_APPROVAL_DISTRICT-DCK")).isEqualTo("DCK");
    // A client scope on some other application's role is not ours.
    assertThat(ResultsRoles.clientNumberFor("FOM_SUBMITTER_FOREST_CLIENT-00012345")).isNull();
    // A role that merely starts with a RESULTS name is not that role.
    assertThat(ResultsRoles.canonicalRoleFor("RESULTS_UPDATE_EXTRA")).isNull();
  }


  @Test
  void readsClientRolesAndDropsFamSidecars() {
    Jwt jwt = jwt()
        .claim("client_roles", List.of(
            "RESULTS_UPDATE_FOREST_CLIENT-00012345",
            "FAM:EXPIRES:2026-09-30:RESULTS_UPDATE_FOREST_CLIENT-00012345"))
        .build();

    assertThat(FamRoles.fromJwt(jwt)).containsExactly("RESULTS_UPDATE_FOREST_CLIENT-00012345");
  }

  @Test
  void fallsBackToResourceAccessForTheAuthorizedParty() {
    Jwt jwt = jwt()
        .claim("azp", "fsp-client")
        .claim("resource_access", Map.of(
            "fsp-client", Map.of("roles", List.of("RESULTS_DECLARATION")),
            "other-client", Map.of("roles", List.of("RESULTS_SYSTEM_ADMIN"))))
        .build();

    assertThat(FamRoles.fromJwt(jwt)).containsExactly("RESULTS_DECLARATION");
  }

  @Test
  void noRolesAnywhereIsAnEmptyList() {
    assertThat(FamRoles.fromJwt(jwt().claim("sub", "x").build())).isEmpty();
  }

  private static Jwt.Builder jwt() {
    return Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(300));
  }
}
