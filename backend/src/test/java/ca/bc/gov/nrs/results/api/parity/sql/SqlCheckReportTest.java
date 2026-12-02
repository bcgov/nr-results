package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.sql.SqlCatalog.Entry;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCatalog.Source;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCheckReport.Result;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCheckReport.Status;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.Kind;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.SqlConstant;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqlCheckReportTest {

  private static final Entry OK = new Entry("a.Ok", Source.STATIC, "SELECT 1 FROM dual");
  private static final Entry BAD = new Entry("a.Bad", Source.DYNAMIC, "SELECT nope FROM the.t");
  private static final Entry LOCK = new Entry("a.Lock", Source.STATIC, "LOCK TABLE the.t IN EXCLUSIVE MODE");

  private SqlCheckReport report() {
    SqlCatalog catalog = new SqlCatalog(List.of(OK, BAD, LOCK),
        List.of(new SqlConstant("a.Bad", " AND x = :x", Kind.FRAGMENT)),
        List.of(new SqlConstant("a.Bad", " AND x = :x", Kind.FRAGMENT)), List.of("a.Odd: timed out"));
    return new SqlCheckReport(catalog, List.of(
        new Result(OK, Status.OK, null, OK.sql()),
        new Result(BAD, Status.FAILED, "ORA-00904: \"NOPE\": invalid identifier\nhttps://docs", BAD.sql()),
        new Result(LOCK, Status.SKIPPED, "EXPLAIN PLAN cannot take this statement type", LOCK.sql())),
        Map.of("PLAN_TABLE", "SYS.PLAN_TABLE$ via PUBLIC synonym, global temporary (SYS$SESSION)"));
  }

  @Test
  void summarisesCountsAndFailures() {
    SqlCheckReport r = report();
    assertThat(r.failures()).extracting(f -> f.entry().owner()).containsExactly("a.Bad");
    assertThat(r.failures().get(0).oraCode()).isEqualTo("ORA-00904");
    assertThat(r.summary())
        .startsWith("3 statements: 1 ok, 1 failed, 1 skipped; 1 dynamic fragments not covered.")
        .contains("{ORA-00904=1}", "Bad: ORA-00904: \"NOPE\": invalid identifier")
        .doesNotContain("https://docs");
  }

  @Test
  void writesMarkdownGroupedByClassAndJson(@TempDir Path dir) throws Exception {
    report().write(dir);

    String md = Files.readString(dir.resolve("sql-check.md"));
    assertThat(md).contains("| **Failed** | 1 |", "### a.Bad (1)", "**ORA-00904**", "SELECT nope FROM the.t",
        "## Skipped", "LOCK TABLE", "## Dynamic SQL not covered", "a.Bad (fragment): `AND x = :x`",
        "a.Odd: timed out", "PLAN_TABLE: SYS.PLAN_TABLE$");

    JsonNode json = new ObjectMapper().readTree(dir.resolve("sql-check.json").toFile());
    assertThat(json.at("/counts/failed").asInt()).isEqualTo(1);
    assertThat(json.at("/counts/statements").asInt()).isEqualTo(3);
    assertThat(json.at("/notOk/0/code").asText()).isEqualTo("ORA-00904");
    assertThat(json.at("/notOk/1/status").asText()).isEqualTo("SKIPPED");
    assertThat(json.at("/uncovered/0/owner").asText()).isEqualTo("a.Bad");
  }

  @Test
  void otherErrorsAreGroupedAsOther() {
    assertThat(new Result(BAD, Status.FAILED, "IO Error: closed", BAD.sql()).oraCode()).isEqualTo("other");
  }
}
