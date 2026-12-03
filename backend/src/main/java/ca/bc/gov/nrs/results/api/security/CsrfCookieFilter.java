package ca.bc.gov.nrs.results.api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Makes every response carry the {@code XSRF-TOKEN} cookie (as nr-fta's CsrfCookieFilter).
 *
 * <p>Spring Security defers the CSRF token until something reads it, so a SPA whose first calls
 * are GETs would never get the cookie and its first write would be refused with 403. Reading the
 * token here, after the CSRF filter has put it on the request, makes
 * {@code CookieCsrfTokenRepository} write the cookie. The SPA sends it back as
 * {@code X-XSRF-TOKEN} on every write (frontend {@code services/apiFetch.ts}).
 */
public class CsrfCookieFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
    if (csrfToken != null) {
      csrfToken.getToken();
    }
    filterChain.doFilter(request, response);
  }
}
