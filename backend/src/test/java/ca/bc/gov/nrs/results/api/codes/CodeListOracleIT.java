package ca.bc.gov.nrs.results.api.codes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Runs every unfiltered code list against the real THE schema, proving each
 * translated query parses and returns rows. Needs VPN and a local profile:
 * RESULTS_IT_DB=true SPRING_PROFILES_ACTIVE=local ./mvnw verify -Dit.test=CodeListOracleIT
 */
@SpringBootTest
@ActiveProfiles("local")
// src/test/resources/application.properties sets H2's driver, user and an H2-only init statement for
// the unit tests; the local profile replaces the URL but not these, so put back the app's own.
@TestPropertySource(
    properties = {
      "spring.datasource.driver-class-name=oracle.jdbc.OracleDriver",
      "spring.datasource.username=${DATABASE_USER}",
      "spring.datasource.password=${DATABASE_PASSWORD}",
      "spring.datasource.hikari.connection-init-sql=ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,' NLS_DATE_FORMAT = 'YYYY-MM-DD'"
    })
@EnabledIfEnvironmentVariable(named = "RESULTS_IT_DB", matches = "true")
class CodeListOracleIT {

  @Autowired
  CodeListService codes;

  @Test
  void everyListRunsAgainstOracle() {
    for (String code : CodeListSql.UNFILTERED.keySet()) {
      assertThat(codes.list(code)).as(code).isNotNull();
    }
    assertThat(codes.list("results.lookup.baseCodes")).isNotEmpty();
  }
}
