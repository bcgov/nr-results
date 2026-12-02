package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.sql.SqlCatalog.Entry;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCheckReport.Result;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCheckReport.Status;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Checks that every statement the backend can issue parses and resolves against the THE schema,
 * without running it: each one goes through {@code EXPLAIN PLAN SET STATEMENT_ID = ... FOR ...}
 * (a DML statement is explained, not executed). The only rows written are this run's PLAN_TABLE
 * rows; they are deleted and the transaction is rolled back at the end, so nothing is left behind.
 *
 * <p>Statements come from {@link SqlCatalog}: SQL constants in the compiled classes plus the
 * runtime-built SQL that {@link DynamicSqlDriver} and {@link SqlSamples} produce. Writes
 * {@code <build.dir>/parity/sql-check.md} and {@code .json} and fails when any statement fails.
 *
 * <pre>
 * RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=SqlCheckOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 *
 * Needs the BC Gov VPN and src/main/resources/application-local.properties (profile "local").
 * Only the datasource is started, not the application.
 */
@SpringBootTest(classes = SqlCheckOracleIT.Config.class)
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
class SqlCheckOracleIT {

  /** Datasource only: no web, security, storage or scheduling beans. */
  @Configuration
  @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
  static class Config {}

  private static final int QUERY_TIMEOUT_SECONDS = 60;

  @Autowired
  DataSource dataSource;

  @Test
  void everyStatementExplainsAgainstOracle() throws Exception {
    SqlCatalog catalog = SqlCatalog.build(SqlCatalog.mainClasses());
    Map<String, String> env = new LinkedHashMap<>();
    List<Result> results = new ArrayList<>();
    String runId = "SQLCHK" + Long.toString(System.currentTimeMillis() % 2_000_000_000L, 36).toUpperCase(Locale.ROOT);

    try (Connection c = dataSource.getConnection()) {
      c.setAutoCommit(false);
      describe(c, env);
      env.put("Statement id prefix", runId);
      boolean nullBinds = false;
      try (Statement st = c.createStatement()) {
        st.setEscapeProcessing(false);
        st.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        int n = 0;
        for (Entry e : catalog.statements()) {
          if (SqlBindRewriter.notExplainable(e.sql())) {
            results.add(new Result(e, Status.SKIPPED, "EXPLAIN PLAN cannot take this statement type", e.sql()));
            continue;
          }
          String checked = SqlBindRewriter.toOracleBinds(e.sql());
          String id = runId + "-" + (++n);
          try {
            explain(st, id, nullBinds ? SqlBindRewriter.toNullBinds(checked) : checked);
            results.add(new Result(e, Status.OK, null, checked));
          } catch (SQLException ex) {
            if (!nullBinds && unbound(ex)) {
              // The driver or server wants every bind bound: explain with NULL in their place.
              nullBinds = true;
              env.put("Binds", "replaced by NULL (unbound binds were rejected: " + firstLine(ex) + ")");
              checked = SqlBindRewriter.toNullBinds(checked);
              try {
                explain(st, id, checked);
                results.add(new Result(e, Status.OK, null, checked));
              } catch (SQLException ex2) {
                results.add(new Result(e, Status.FAILED, ex2.getMessage(), checked));
              }
            } else {
              results.add(new Result(e, Status.FAILED, ex.getMessage(), checked));
            }
          }
        }
        env.putIfAbsent("Binds", "native unbound binds (:b1, :b2, ...)");
        int deleted = st.executeUpdate("DELETE FROM plan_table WHERE statement_id LIKE '" + runId + "-%'");
        env.put("PLAN_TABLE rows removed", String.valueOf(deleted));
      } finally {
        c.rollback();
      }
    }

    SqlCheckReport report = new SqlCheckReport(catalog, results, env);
    Path dir = SqlCatalog.mainClasses().getParent().resolve("parity");
    report.write(dir);
    System.out.println("SQL check: " + report.summary() + "\nReport: " + dir.resolve("sql-check.md"));
    assertThat(report.failures()).as(report.summary()).isEmpty();
  }

  private static void explain(Statement st, String id, String sql) throws SQLException {
    st.execute("EXPLAIN PLAN SET STATEMENT_ID = '" + id + "' FOR " + sql);
  }

  /** ORA-01008 not all variables bound; ORA-17041 / ORA-17004 driver-side missing parameter. */
  private static boolean unbound(SQLException e) {
    String m = String.valueOf(e.getMessage());
    return m.contains("ORA-01008") || m.contains("ORA-17041") || m.contains("Missing IN or OUT");
  }

  /** Records who we are connected as and where PLAN_TABLE points (a global temporary table normally). */
  private static void describe(Connection c, Map<String, String> env) throws SQLException {
    try (Statement st = c.createStatement()) {
      try (ResultSet rs = st.executeQuery(
          "SELECT USER, SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA'), SYS_CONTEXT('USERENV', 'DB_NAME') FROM dual")) {
        if (rs.next()) {
          env.put("Database user", rs.getString(1));
          env.put("Current schema", rs.getString(2));
          env.put("Database", rs.getString(3));
        }
      }
      String target = "not found";
      try (ResultSet rs = st.executeQuery(
          "SELECT temporary, duration FROM user_tables WHERE table_name = 'PLAN_TABLE'")) {
        if (rs.next()) {
          env.put("PLAN_TABLE", "own table" + ("Y".equals(rs.getString(1))
              ? ", global temporary (" + rs.getString(2) + ")" : ", NOT temporary"));
          return;
        }
      }
      try (ResultSet rs = st.executeQuery(
          "SELECT s.owner, s.table_owner, s.table_name, t.temporary, t.duration FROM all_synonyms s"
              + " LEFT JOIN all_tables t ON t.owner = s.table_owner AND t.table_name = s.table_name"
              + " WHERE s.synonym_name = 'PLAN_TABLE' AND s.owner IN ('PUBLIC', USER)"
              + " ORDER BY DECODE(s.owner, 'PUBLIC', 2, 1)")) {
        if (rs.next()) {
          target = rs.getString(2) + "." + rs.getString(3) + " via " + rs.getString(1) + " synonym"
              + ("Y".equals(rs.getString(4)) ? ", global temporary (" + rs.getString(5) + ")" : ", NOT temporary");
        }
      } catch (SQLException e) {
        target = "unknown (" + firstLine(e) + ")";
      }
      env.put("PLAN_TABLE", target);
    }
  }

  private static String firstLine(SQLException e) {
    String m = String.valueOf(e.getMessage());
    int nl = m.indexOf('\n');
    return nl < 0 ? m : m.substring(0, nl);
  }
}
