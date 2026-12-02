package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.sql.DynamicSqlDriver.Issued;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DynamicSqlDriverTest {

  private static final String INBOX = "ca.bc.gov.nrs.results.api.inbox.Inbox201Dao";
  private static final String PROJ = "ca.bc.gov.nrs.results.api.projects.Proj520Query";

  @Test
  void spotsGeneratedValuesSplicedIntoSql() {
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM the.Y WHERE b = ?", Set.of("Y"))).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM the.null WHERE b = ?", Set.of())).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM the. WHERE b = ?", Set.of(""))).isTrue();
    assertThat(DynamicSqlDriver.isTainted("UPDATE  x SET a = ?", Set.of(""))).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM the.t WHERE b = ? AND", Set.of())).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM the.t WHERE 1 FOR UPDATE", Set.of("1"))).isTrue();
    assertThat(DynamicSqlDriver.isTainted("UPDATE the.t SET a != ? WHERE b = ?", Set.of("a != :a"))).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT CASE WHEN EXISTS () THEN 1 END FROM dual", Set.of())).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT the.:ord.NEXTVAL FROM dual", Set.of())).isTrue();
    assertThat(DynamicSqlDriver.isTainted("SELECT the.a = :ord, .NEXTVAL FROM dual", Set.of("a = :ord, "))).isTrue();
  }

  @Test
  void keepsProperStatements() {
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM the.t WHERE b = ? AND c = 'Y'", Set.of("Y"))).isFalse();
    assertThat(DynamicSqlDriver.isTainted("SELECT 1 FROM dual WHERE 1 = 1", Set.of("1"))).isFalse();
    assertThat(DynamicSqlDriver.isTainted("SELECT a FROM (SELECT a FROM the.t) x", Set.of())).isFalse();
    assertThat(DynamicSqlDriver.isTainted("SELECT ROUND(a, 0.0005) FROM the.t", Set.of(""))).isFalse();
  }

  @Test
  void harvestsSqlFromReturnedQueryRecords() {
    record Query(String sql, Object params) {}
    List<Issued> out = new ArrayList<>();
    DynamicSqlDriver.harvest("X", List.of(new Query("SELECT a FROM the.t", null), "not sql",
        Map.of("k", "DELETE FROM the.t WHERE a = :a")), out, 0);
    assertThat(out).extracting(Issued::sql)
        .containsExactlyInAnyOrder("SELECT a FROM the.t", "DELETE FROM the.t WHERE a = :a");
  }

  @Test
  void resolvesValueExpressionsFromApplicationProperties() {
    DynamicSqlDriver d = new DynamicSqlDriver(Set.of());
    assertThat(d.resolve("${no.such.key:fallback}")).isEqualTo("fallback");
    assertThat(d.resolve("literal")).isEqualTo("literal");
    d.close();
  }

  @Test
  void drivesRealDaosOnARecordingDataSource() {
    try (DynamicSqlDriver d = new DynamicSqlDriver(Set.of(INBOX))) {
      List<Issued> issued = d.drive(List.of(INBOX));
      assertThat(issued).isNotEmpty().allSatisfy(i -> assertThat(i.owner()).isEqualTo(INBOX));
      assertThat(issued).extracting(Issued::sql).anyMatch(s -> s.contains("FROM the.opening op"));
    }
  }

  @Test
  void samplesCallBuildersWithChosenInputs() {
    try (DynamicSqlDriver d = new DynamicSqlDriver(Set.of(PROJ))) {
      Object request = d.record("ca.bc.gov.nrs.results.api.projects.Proj520Request",
          Map.of("searchProjectId", "SU2024DCK001"));
      List<Issued> issued = d.sample(PROJ, "build", request);
      assertThat(issued).singleElement().satisfies(i -> {
        assertThat(i.owner()).isEqualTo(PROJ);
        assertThat(i.sql()).contains("p.silv_base_code = UPPER(:base)", "p.project_sequence = UPPER(:seq)");
      });
    }
  }
}
