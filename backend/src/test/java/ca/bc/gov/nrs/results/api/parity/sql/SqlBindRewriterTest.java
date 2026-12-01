package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SqlBindRewriterTest {

  @Test
  void renamesNamedAndPositionalBinds() {
    assertThat(SqlBindRewriter.toOracleBinds("SELECT a FROM t WHERE b = :b AND c IN (?, ?) AND d = :date"))
        .isEqualTo("SELECT a FROM t WHERE b = :b1 AND c IN (:b2, :b3) AND d = :b4");
  }

  @Test
  void leavesLiteralsCommentsAndOperatorsAlone() {
    String sql = "SELECT TO_CHAR(d, 'HH24:MI:SS'), \"A:B\" FROM t -- :x ?\n"
        + "WHERE /* :y ? */ e = :e AND f := g AND h::int = 1";
    assertThat(SqlBindRewriter.toOracleBinds(sql)).isEqualTo(
        "SELECT TO_CHAR(d, 'HH24:MI:SS'), \"A:B\" FROM t -- :x ?\n"
            + "WHERE /* :y ? */ e = :b1 AND f := g AND h::int = 1");
  }

  @Test
  void handlesEscapedQuotesAndTrailingSemicolon() {
    assertThat(SqlBindRewriter.toOracleBinds("SELECT 'it''s :x' FROM t WHERE a = ?;"))
        .isEqualTo("SELECT 'it''s :x' FROM t WHERE a = :b1");
  }

  @Test
  void nullBindsReplaceOnlyGeneratedBinds() {
    assertThat(SqlBindRewriter.toNullBinds("SELECT ':b1' FROM t WHERE a = :b1 AND b = :b12"))
        .isEqualTo("SELECT ':b1' FROM t WHERE a = NULL AND b = NULL");
  }

  @Test
  void knowsWhatExplainPlanCannotTake() {
    assertThat(SqlBindRewriter.notExplainable("LOCK TABLE the.t IN EXCLUSIVE MODE")).isTrue();
    assertThat(SqlBindRewriter.notExplainable("BEGIN x; END;")).isTrue();
    assertThat(SqlBindRewriter.notExplainable("{call the.p(?)}")).isTrue();
    assertThat(SqlBindRewriter.notExplainable("CREATE TABLE t (a NUMBER)")).isTrue();
    assertThat(SqlBindRewriter.notExplainable("INSERT INTO t (a) VALUES (1) RETURNING a INTO :a")).isTrue();
    assertThat(SqlBindRewriter.notExplainable("SELECT a FROM t FOR UPDATE NOWAIT")).isFalse();
    assertThat(SqlBindRewriter.notExplainable("SELECT 'RETURNING x INTO y' FROM dual")).isFalse();
    assertThat(SqlBindRewriter.notExplainable("UPDATE t SET a = 1")).isFalse();
  }
}
