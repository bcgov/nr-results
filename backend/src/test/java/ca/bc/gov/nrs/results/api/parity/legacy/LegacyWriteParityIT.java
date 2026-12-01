package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Change;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Snapshot;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Table;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Window;
import ca.bc.gov.nrs.results.api.parity.legacy.WriteScenario.Setup;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Write parity against the legacy PL/SQL on TEST: each {@link WriteScenarios} scenario runs once through the
 * legacy procedure and once through the new service, each in its own transaction on the same starting data,
 * captures the before/after rows of the touched tables and the RESULTS_AUDIT_EVENT / DETAIL rows created,
 * ALWAYS ROLLS BACK, and diffs the two effects (generated ids and run timestamps neutralised).
 *
 * <p>Safety: needs RESULTS_IT_DB=true and RESULTS_IT_WRITE=true; refuses any scenario whose legacy package (or
 * anything it depends on, or a trigger on its tables) contains COMMIT, ROLLBACK, PRAGMA AUTONOMOUS_TRANSACTION or
 * dynamic DDL; checks after each scenario that the tables are back to their starting rows and fails hard if not.
 *
 * <pre>
 * RESULTS_IT_DB=true RESULTS_IT_WRITE=true SPRING_PROFILES_ACTIVE=local ./mvnw -B verify \
 *     -Dit.test=LegacyWriteParityIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@SpringBootTest(properties = "results.mail.send-enabled=false")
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
@EnabledIfEnvironmentVariable(named = "RESULTS_IT_WRITE", matches = "true")
class LegacyWriteParityIT {

  private static final Logger LOG = LoggerFactory.getLogger(LegacyWriteParityIT.class);

  @Autowired NamedParameterJdbcTemplate jdbc;
  @Autowired JdbcTemplate plainJdbc;
  @Autowired PlatformTransactionManager tm;
  @Autowired ApplicationContext beans;
  @Autowired UserContextService users;

  /** One side's run: its snapshots, window and outcome. */
  record Run(Snapshot before, Snapshot after, Window window, Set<String> errorKeys, String outcome) {}

  @Test
  void legacyWritesMatchTheNewServices() throws Exception {
    ParitySupport.signIn();
    try {
      UserContext user = users.current();
      WriteScenario.Context ctx = new WriteScenario.Context(jdbc, beans, user, ParitySupport.roles(),
          ParitySupport.configuredOpenings());
      ParityReport report = new ParityReport("Legacy write parity", ExpectedDifferences.load())
          .context("User", user.userId() + " roles " + ParitySupport.roles())
          .context("Safety", "every run rolled back; packages checked for COMMIT / autonomous transactions; "
              + "tables re-read after each scenario");
      LegacyProcCaller caller = new LegacyProcCaller(plainJdbc);
      List<String> notRolledBack = new ArrayList<>();
      for (WriteScenario sc : WriteScenarios.all()) {
        if (!ParitySupport.screenSelected(sc.id())) continue;
        runScenario(report, sc, ctx, caller, notRolledBack);
      }
      Path md = report.write("write-parity");
      LOG.info("Write parity report: {} ({} unexpected differences)", md.toAbsolutePath(), report.unexpectedFailures());
      assertThat(notRolledBack).as("rows left behind (must never happen)").isEmpty();
      if (ParitySupport.strict()) assertThat(report.unexpectedFailures()).as("unexpected differences, see " + md).isZero();
    } finally {
      ParitySupport.signOut();
    }
  }

  private void runScenario(ParityReport report, WriteScenario sc, WriteScenario.Context ctx, LegacyProcCaller caller,
      List<String> notRolledBack) {
    Optional<Setup> prepared;
    try {
      prepared = sc.prepare().prepare(ctx);
    } catch (RuntimeException e) {
      report.skipped(sc.id(), "-", "prepare failed: " + ReadComparator.rootMessage(e));
      return;
    }
    if (prepared.isEmpty()) {
      report.skipped(sc.id(), "-", "no suitable data on this database");
      return;
    }
    Setup s = prepared.get();
    List<Table> tables = sc.tables().tables(s);
    List<String> problems;
    try {
      problems = ParitySupport.commitProblems(jdbc, sc.legacyPkg(), tables.stream().map(Table::name).toList(), false);
    } catch (RuntimeException e) {
      problems = List.of("commit check failed: " + ReadComparator.rootMessage(e));
    }
    if (!problems.isEmpty()) {
      report.skipped(sc.id(), s.subject(), "refused: " + String.join("; ", problems));
      return;
    }
    long auditMark = jdbc.queryForObject("SELECT NVL(MAX(results_audit_event_id), 0) FROM the.results_audit_event",
        new MapSqlParameterSource(), Long.class);
    Map<String, Object> params = s.params(auditMark);
    Snapshot start = ParitySupport.snapshot(jdbc, tables, params);

    Run legacy = side(tables, params, () -> {
      LegacyResult r = sc.legacy().run(ctx, s, caller);
      String msg = r.errorMessage();
      return new Object[] {new TreeSet<>(LegacyResult.errorKeys(onlyErrors(msg))), msg.isEmpty() ? "ok" : msg};
    });
    Run modern = side(tables, params, () -> {
      try {
        Object result = sc.modern().run(ctx, s);
        return new Object[] {new TreeSet<String>(), result == null ? "ok" : "ok (" + result.getClass().getSimpleName() + ")"};
      } catch (Exception e) {
        ModernResult f = ModernResult.failed(e);
        return new Object[] {new TreeSet<>(f.errorKeys()),
            f.exception() != null ? f.exception() : String.join("; ", f.errorKeys())};
      }
    });

    List<Finding> found = new ArrayList<>();
    if (!legacy.before().equals(start) || !modern.before().equals(start)) {
      found.add(Finding.of(sc.id(), s.subject(), "starting data", Kind.EXCEPTION, "changed between runs",
          "concurrent activity on the database?"));
    }
    if (!legacy.errorKeys().equals(modern.errorKeys())) {
      found.add(Finding.of(sc.id(), s.subject(), "outcome", Kind.ERROR, legacy.outcome(), modern.outcome()));
    }
    Map<String, Change> le = TableEffects.effects(tables, legacy.before(), legacy.after(), legacy.window());
    Map<String, Change> me = TableEffects.effects(tables, modern.before(), modern.after(), modern.window());
    found.addAll(TableEffects.compare(sc.id(), s.subject(), tables, le, me, legacy.after(), modern.after(),
        legacy.window(), modern.window()));
    for (Table t : tables) {
      found.add(Finding.of(sc.id(), s.subject(), t.name(), Kind.SKIPPED, le.get(t.name()).describe(),
          me.get(t.name()).describe()).withNote("effect summary"));
    }
    report.compared(sc.id(), s.subject(), found);

    Snapshot end = ParitySupport.snapshot(jdbc, tables, params);
    if (!end.equals(start)) {
      notRolledBack.add(sc.id() + " " + s.subject());
      LOG.error("Scenario {} left rows behind on {}", sc.id(), s.subject());
    }
  }

  /** One side in its own always-rolled-back transaction: snapshot, run, snapshot. */
  private Run side(List<Table> tables, Map<String, Object> params, java.util.function.Supplier<Object[]> work) {
    return ParitySupport.rolledBack(tm, () -> {
      Snapshot before = ParitySupport.snapshot(jdbc, tables, params);
      LocalDateTime from = dbNow();
      Object[] outcome;
      try {
        outcome = work.get();
      } catch (RuntimeException e) {
        outcome = new Object[] {new TreeSet<>(Set.of("exception")), "exception: " + ReadComparator.rootMessage(e)};
      }
      LocalDateTime to = dbNow();
      Snapshot after = ParitySupport.snapshot(jdbc, tables, params);
      @SuppressWarnings("unchecked")
      Set<String> keys = (Set<String>) outcome[0];
      return new Run(before, after, new Window(from, to), keys, (String) outcome[1]);
    });
  }

  /** The database clock (SYSDATE is what the procs and the services write). */
  private LocalDateTime dbNow() {
    return LocalDateTime.parse(jdbc.queryForObject("SELECT TO_CHAR(SYSDATE, 'YYYY-MM-DD\"T\"HH24:MI:SS') FROM dual",
        new MapSqlParameterSource(), String.class));
  }

  /** Error tokens only: {@code ~W} warnings committed in legacy (the action treated them as success). */
  static String onlyErrors(String message) {
    StringBuilder b = new StringBuilder();
    for (String t : message.split(";")) {
      if (!t.isBlank() && !t.strip().endsWith("~W")) b.append(t).append(';');
    }
    return b.toString();
  }
}
