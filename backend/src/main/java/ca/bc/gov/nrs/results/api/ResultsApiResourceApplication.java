package ca.bc.gov.nrs.results.api;

import ca.bc.gov.nrs.results.api.security.CsrfCookieFilter;
import lombok.val;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * The type School api resource application.
 */
@SpringBootApplication
@EnableCaching
public class ResultsApiResourceApplication {
  /**
   * The entry point of application.
   *
   * @param args the input arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(ResultsApiResourceApplication.class, args);
  }

  /**
   * Thread pool task scheduler thread pool task scheduler.
   *
   * @return the thread pool task scheduler
   */
  @Bean
  public ThreadPoolTaskScheduler threadPoolTaskScheduler() {
    val threadPoolTaskScheduler = new ThreadPoolTaskScheduler();
    threadPoolTaskScheduler.setPoolSize(5);
    return threadPoolTaskScheduler;
  }

  /**
   * The type Web security configuration. Add security exceptions for swagger UI and prometheus.
   */
  @Configuration
  @EnableMethodSecurity
  static
  class WebSecurityConfiguration {

    /**
     * Instantiates a new Web security configuration. This makes sure that security context is
     * propagated to async threads as well.
     */
    public WebSecurityConfiguration() {
      super();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
      http
              // CSRF on, as nr-fta: a double-submit cookie. Every response sets a
              // readable XSRF-TOKEN cookie (CsrfCookieFilter) and a write must echo
              // it in X-XSRF-TOKEN (the SPA does: services/apiFetch.ts). The
              // resource server below exempts requests carrying a Bearer token, as
              // they hold no ambient credential to forge with, so this guards any
              // write authenticated otherwise. The cookie is the token's only
              // store, so the API stays stateless. (CsrfProtectionTest)
              .csrf(csrf -> csrf
                      .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                      .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
              .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
              .authorizeHttpRequests(auth -> auth
                      // Only the two actuator endpoints we actually expose
                      // (management.endpoints.web.exposure.include=health,
                      // prometheus) are anonymous — for k8s health probes and
                      // Prometheus scraping. No broad /actuator/** wildcard, so
                      // any other management endpoint stays authenticated.
                      .requestMatchers("/v3/api-docs/**",
                              "/actuator/health", "/actuator/prometheus",
                              "/swagger-ui/**").permitAll()
                      .anyRequest().authenticated()
              )
              .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
              .oauth2ResourceServer(oauth2 -> oauth2
                      .jwt(Customizer.withDefaults())
              );
      return http.build();
    }
  }

}
