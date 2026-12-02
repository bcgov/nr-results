package ca.bc.gov.nrs.results.api.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class MailTokenUserDirectoryTest {

  private final MailTokenUserDirectory directory = new MailTokenUserDirectory();

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  private static void signIn(Map<String, Object> claims) {
    Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "none").issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(60)).subject("guid@idir");
    claims.forEach(b::claim);
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(b.build()));
  }

  @Test
  void theSignedInUserComesFromTheToken() {
    signIn(Map.of("identity_provider", "idir", "idir_username", "JSMITH", "email", "jane.smith@gov.bc.ca",
        "display_name", "Smith, Jane WLRS:EX"));
    assertThat(directory.find("IDIR\\JSMITH"))
        .contains(new MailRecipient("jane.smith@gov.bc.ca", "Smith, Jane WLRS:EX"));
  }

  @Test
  void anotherUserIsNotFound() {
    signIn(Map.of("identity_provider", "idir", "idir_username", "JSMITH", "email", "j@gov.bc.ca"));
    assertThat(directory.find("IDIR\\OTHER")).isEmpty();
    assertThat(directory.find("")).isEmpty();
  }

  @Test
  void noEmailClaimIsAUserWithoutAnAddress() {
    signIn(Map.of("identity_provider", "idir", "idir_username", "JSMITH"));
    assertThat(directory.find("IDIR\\JSMITH")).contains(new MailRecipient("", "IDIR\\JSMITH"));
  }

  @Test
  void noAuthenticationIsNotFound() {
    assertThat(directory.find("IDIR\\JSMITH")).isEmpty();
  }
}
