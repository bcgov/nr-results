package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.parity.legacy.ExpectedDifferences.Rule;
import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** PL/SQL commit check, the allow-list and the report writer. */
class ParitySafetyAndReportTest {

  @Test
  void findsCommitsAutonomousTransactionsAndDynamicDdl() {
    String body = """
        PROCEDURE a IS
          PRAGMA AUTONOMOUS_TRANSACTION;
        BEGIN
          UPDATE t SET x = 1;
          COMMIT;
        EXCEPTION WHEN OTHERS THEN ROLLBACK;
        END;
        PROCEDURE b IS BEGIN EXECUTE IMMEDIATE 'TRUNCATE TABLE x'; END;
        """;
    assertThat(PlsqlSafety.scan("PKG", body)).containsExactly(
        "PKG line 8: dynamic DDL (implicit commit)", "PKG line 5: COMMIT", "PKG line 6: ROLLBACK",
        "PKG line 2: PRAGMA AUTONOMOUS_TRANSACTION");
  }

  @Test
  void ignoresCommentsStringsAndSavepointRollbacks() {
    String body = """
        -- the java will commit; or rollback;
        /* COMMIT;
           PRAGMA AUTONOMOUS_TRANSACTION */
        v := 'COMMIT;';
        ROLLBACK TO results_savepoint;
        v_commit_flag := 'Y';
        """;
    assertThat(PlsqlSafety.scan("PKG", body)).isEmpty();
    assertThat(PlsqlSafety.scan("PKG", null)).isEmpty();
  }

  @Test
  void allowListMarksMatchingFindingsAsExpected() {
    ExpectedDifferences ed = new ExpectedDifferences(List.of(
        new Rule("R59", "315", null, "ORDER", "P_RESULTS", null, null, "deterministic"),
        new Rule("R60", "316", null, "ERROR", "error", "(?i).*ORA-01403.*", "ok", "fixed")));
    Finding order = Finding.of("315", "o", "P_RESULTS", Kind.ORDER, "1 ; 2", "2 ; 1");
    assertThat(ed.classify(order).register()).isEqualTo("R59");
    assertThat(ed.classify(order).isUnexpectedFailure()).isFalse();
    Finding err = Finding.of("316", "o", "error", Kind.ERROR, "exception: ORA-01403: no data found", "ok");
    assertThat(ed.classify(err).register()).isEqualTo("R60");
    Finding other = Finding.of("316", "o", "error", Kind.ERROR, "results.x;", "ok");
    assertThat(ed.classify(other).isUnexpectedFailure()).isTrue();
    assertThatThrownBy(() -> new ExpectedDifferences(List.of(new Rule(" ", null, null, null, null, null, null, null))))
        .hasMessageContaining("register id");
  }

  @Test
  void theAllowListLoadsAndOnlyCitesFixedOrChangedRegisterRows() throws IOException {
    List<Rule> rules = ExpectedDifferences.load().rules();
    assertThat(rules).isNotEmpty();
    for (Rule r : rules) {
      assertThat(r.note()).as(r.register()).isNotBlank();
      for (String regex : new String[] {r.screen(), r.subject(), r.kind(), r.location(), r.legacy(), r.modern()}) {
        if (regex != null) Pattern.compile(regex);
      }
    }
    Path plan = Path.of("../docs/migration-plan.md");
    Assumptions.assumeTrue(Files.exists(plan), "docs/migration-plan.md not in the checkout");
    String text = Files.readString(plan);
    for (Rule r : rules) {
      Matcher m = Pattern.compile("^\\| " + Pattern.quote(r.register()) + " \\|(.*)$", Pattern.MULTILINE).matcher(text);
      assertThat(m.find()).as(r.register() + " in the register").isTrue();
      assertThat(m.group(1)).as(r.register() + " decision").containsAnyOf("Fixed", "**Fix", "**Change");
    }
  }

  @Test
  void reportWritesMarkdownAndJson(@TempDir Path dir) throws IOException {
    String old = System.getProperty("parity.report.dir");
    System.setProperty("parity.report.dir", dir.toString());
    try {
      ParityReport report = new ParityReport("Legacy read parity", new ExpectedDifferences(List.of(
          new Rule("R59", "315", null, "ORDER", null, null, null, "deterministic order"))));
      report.context("User", "IDIR\\PARITY_TEST");
      report.compared("315", "opening 1", List.of(
          Finding.of("315", "opening 1", "P_RESULTS", Kind.ORDER, "1 ; 2", "2 ; 1"),
          Finding.of("315", "opening 1", "P_TRIAL_COMMENT ~ trialComment", Kind.VALUE, "Yes", "No|x"),
          Finding.of("315", "opening 1", "P_NAR ~ narArea", Kind.FORMAT, "1.50", "1.5"),
          Finding.of("315", "opening 1", "P_X", Kind.UNMAPPED_LEGACY, "v", "")));
      report.skipped("316", "opening 1", "nothing to compare on this opening");
      assertThat(report.unexpectedFailures()).isEqualTo(1);
      Path md = report.write("read-parity");
      String text = Files.readString(md);
      assertThat(text).contains("# Legacy read parity", "| 315 | 1 | 0 | 1 | 1 | 0 | 1 | 1 |",
          "### Unexpected differences (1)", "No\\|x", "### Expected differences (register) (1)", "| R59 |",
          "### Format-only differences (1)", "### Unmapped fields (1;", "opening 1 skipped");
      assertThat(dir.resolve("read-parity.json")).exists();
      assertThat(Files.readString(dir.resolve("read-parity.json"))).contains("\"register\" : \"R59\"");
    } finally {
      if (old == null) System.clearProperty("parity.report.dir");
      else System.setProperty("parity.report.dir", old);
    }
  }
}
