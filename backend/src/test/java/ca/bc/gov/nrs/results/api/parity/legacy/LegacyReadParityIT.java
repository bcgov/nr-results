package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import ca.bc.gov.nrs.results.api.parity.legacy.ReadScreen.Case;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Read parity against the legacy PL/SQL still installed on TEST (docs/migration-plan.md "Porting conventions" 7;
 * docs/parity-testing.md "Legacy parity"). For each sampled opening and each screen in {@link ReadScreens}, calls
 * the legacy GET procedure and the new service with the same test user, and diffs them field by field. Every call
 * runs in its own transaction that is always rolled back (legacy GETs write the RESULTS_TOMBSTONE_TEMP temporary
 * table and package globals). Writes {@code target/parity/read-parity.md} and {@code .json}.
 *
 * <pre>
 * RESULTS_IT_DB=true SPRING_PROFILES_ACTIVE=local ./mvnw -B verify -Dit.test=LegacyReadParityIT -Dtest=none \
 *     -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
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
class LegacyReadParityIT {

  private static final Logger LOG = LoggerFactory.getLogger(LegacyReadParityIT.class);

  @Autowired NamedParameterJdbcTemplate jdbc;
  @Autowired JdbcTemplate plainJdbc;
  @Autowired PlatformTransactionManager tm;
  @Autowired ApplicationContext beans;
  @Autowired UserContextService users;

  @Test
  void legacyScreensMatchTheNewServices() throws Exception {
    ParitySupport.signIn();
    try {
      UserContext user = users.current();
      ReadScreen.Context ctx = new ReadScreen.Context(jdbc, beans, user, ParitySupport.roles());
      List<String> sampleProblems = new ArrayList<>();
      Map<Long, List<String>> openings = ParitySampler.sample(jdbc, ParitySupport.configuredOpenings(),
          Integer.parseInt(ParitySupport.env(ParitySupport.ENV_SAMPLE, "1")), sampleProblems);

      ParityReport report = new ParityReport("Legacy read parity", ExpectedDifferences.load())
          .context("User", user.userId() + " roles " + ParitySupport.roles() + " ministry=" + user.ministry()
              + " org=" + user.orgUnitNo() + " client=" + user.clientNumber())
          .context("Openings", openings)
          .context("Sample problems", sampleProblems.isEmpty() ? "none" : String.join("; ", sampleProblems));

      LegacyProcCaller caller = new LegacyProcCaller(plainJdbc);
      Map<String, List<String>> safety = new HashMap<>();
      Map<String, String> arity = new HashMap<>();
      for (ReadScreen screen : ReadScreens.all()) {
        if (!ParitySupport.screenSelected(screen.id())) continue;
        List<Long> targets = screen.perOpening() ? new ArrayList<>(openings.keySet()) : Collections.singletonList(null);
        for (Long openingId : targets) {
          String where = openingId == null ? "search" : "opening " + openingId;
          List<Case> cases;
          try {
            cases = screen.cases().build(ctx, openingId);
          } catch (Exception e) {
            report.skipped(screen.id(), where, "case setup failed: " + ReadComparator.rootMessage(e));
            continue;
          }
          if (cases.isEmpty()) report.skipped(screen.id(), where, "nothing to compare on this opening");
          for (Case c : cases) run(report, screen, c, caller, safety, arity);
        }
      }
      Path md = report.write("read-parity");
      LOG.info("Read parity report: {} ({} unexpected differences)", md.toAbsolutePath(), report.unexpectedFailures());
      if (ParitySupport.strict()) assertThat(report.unexpectedFailures()).as("unexpected differences, see " + md).isZero();
    } finally {
      ParitySupport.signOut();
    }
  }

  private void run(ParityReport report, ReadScreen screen, Case c, LegacyProcCaller caller,
      Map<String, List<String>> safety, Map<String, String> arity) {
    String pkg = c.signature().pkg();
    List<String> problems = safety.computeIfAbsent(pkg, p -> {
      try {
        return ParitySupport.commitProblems(jdbc, p, List.of(), true);
      } catch (RuntimeException e) {
        return List.of("commit check failed: " + ReadComparator.rootMessage(e));
      }
    });
    if (!problems.isEmpty()) {
      report.skipped(screen.id(), c.subject(), "refused, " + pkg + " may commit: " + String.join("; ", problems));
      return;
    }
    String arityProblem = arity.computeIfAbsent(c.signature().pkg() + "." + c.signature().proc(), k -> {
      try {
        String p = caller.checkArity(c.signature());
        return p == null ? "" : p;
      } catch (RuntimeException e) {
        return "";
      }
    });
    List<Finding> found = new ArrayList<>();
    if (!arityProblem.isEmpty()) {
      found.add(Finding.of(screen.id(), c.subject(), c.signature().pkg() + "." + c.signature().proc(), Kind.SKIPPED,
          arityProblem, ""));
    }
    LegacyResult legacy = null;
    Throwable legacyFailure = null;
    try {
      legacy = ParitySupport.rolledBack(tm, () -> caller.call(c.signature(), c.legacyInputs()));
    } catch (RuntimeException e) {
      legacyFailure = e;
    }
    ModernResult modern = ParitySupport.rolledBack(tm, () -> {
      try {
        return ModernResult.of(c.modern().call());
      } catch (Exception e) {
        return ModernResult.failed(e);
      }
    });
    found.addAll(ReadComparator.compare(screen.id(), c.subject(), c.mapping(), legacy, legacyFailure, modern));
    report.compared(screen.id(), c.subject(), found);
  }
}
