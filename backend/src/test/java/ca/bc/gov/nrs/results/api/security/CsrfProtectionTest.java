package ca.bc.gov.nrs.results.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * CSRF is on (ResultsApiResourceApplication). Spring's resource server exempts a request that
 * carries a Bearer token (it has no ambient credential a forged cross-site request could ride
 * on), so the SPA's calls are unaffected; any other write must echo the XSRF-TOKEN cookie in
 * X-XSRF-TOKEN, and is refused before authentication is even tried.
 *
 * <p>Uses no Bearer token (and so none of Spring Security's {@code jwt()} helper, which skips
 * CSRF) and not the {@code csrf()} helper, which swaps the filter's token store for the rest of
 * a cached context; hence a fresh context.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = ClassMode.BEFORE_CLASS)
class CsrfProtectionTest {

  private static final String WRITE = "/api/v1/results/objective-search";
  private static final String COOKIE = "XSRF-TOKEN";
  private static final String HEADER = "X-XSRF-TOKEN";

  @Autowired
  MockMvc mvc;

  private static MockHttpServletRequestBuilder write() {
    return post(WRITE).contentType(MediaType.APPLICATION_JSON).content("{}");
  }

  /** The cookie a first (safe) call hands out. */
  private Cookie issuedCookie() throws Exception {
    Cookie c = mvc.perform(get("/actuator/health")).andReturn().getResponse().getCookie(COOKIE);
    assertThat(c).as("XSRF-TOKEN cookie").isNotNull();
    return c;
  }

  @Test
  void aReadNeedsNoTokenAndHandsOutAReadableCookie() throws Exception {
    mvc.perform(get("/actuator/health"))
        .andExpect(cookie().exists(COOKIE))
        .andExpect(cookie().httpOnly(COOKIE, false));
  }

  @Test
  void aWriteWithoutTheTokenIsRefusedBeforeAuthentication() throws Exception {
    mvc.perform(write()).andExpect(status().isForbidden());
  }

  @Test
  void aWriteWithTheCookieButNoHeaderIsRefused() throws Exception {
    mvc.perform(write().cookie(issuedCookie())).andExpect(status().isForbidden());
  }

  @Test
  void aWriteWithAHeaderNotMatchingTheCookieIsRefused() throws Exception {
    mvc.perform(write().cookie(issuedCookie()).header(HEADER, "forged"))
        .andExpect(status().isForbidden());
  }

  @Test
  void aWriteEchoingTheCookiePassesCsrfAndReachesAuthentication() throws Exception {
    Cookie c = issuedCookie();
    // Past the CSRF check, the missing Bearer token is what refuses it: 401, not 403.
    mvc.perform(write().cookie(c).header(HEADER, c.getValue())).andExpect(status().isUnauthorized());
  }
}
