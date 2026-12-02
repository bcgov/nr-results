package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.sql.RecordingDataSource.RowMode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class RecordingDataSourceTest {

  private final RecordingDataSource ds = new RecordingDataSource();
  private final NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(ds);

  @Test
  void recordsWhatSpringSendsToTheDriver() {
    jdbc.queryForList("SELECT a FROM t WHERE b IN (:ids) AND c = :c",
        new MapSqlParameterSource("ids", List.of(1, 2, 3)).addValue("c", "x"), String.class);
    jdbc.update("UPDATE t SET a = :a", new MapSqlParameterSource("a", 1));

    assertThat(ds.recorded()).containsExactly(
        "SELECT a FROM t WHERE b IN (?, ?, ?) AND c = ?", "UPDATE t SET a = ?");
  }

  @Test
  void rowModesShapeQueryResults() {
    MapSqlParameterSource none = new MapSqlParameterSource();
    ds.rows(RowMode.NONE);
    assertThat(jdbc.queryForList("SELECT a FROM t", none, String.class)).isEmpty();
    ds.rows(RowMode.ONE);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t", none, Integer.class)).isEqualTo(1);
    ds.rows(RowMode.ONE_THEN_NONE);
    ds.clear();
    assertThat(jdbc.queryForList("SELECT a FROM t", none, String.class)).hasSize(1);
    assertThat(jdbc.queryForList("SELECT a FROM t", none, String.class)).isEmpty();
    ds.rows(RowMode.ALTERNATE);
    ds.clear();
    assertThat(jdbc.queryForList("SELECT a FROM t", none, Long.class)).containsExactly(1L);
    assertThat(jdbc.queryForList("SELECT a FROM t", none, Long.class)).isEmpty();
    assertThat(jdbc.update("DELETE FROM t", none)).isEqualTo(1);
  }

  @Test
  void attributesEachStatementToNoAppClassWhenCalledFromTests() {
    jdbc.update("DELETE FROM t", new MapSqlParameterSource());
    assertThat(ds.recordedWithOwner()).singleElement()
        .satisfies(r -> assertThat(r.owner()).isEqualTo("?"));
  }
}
