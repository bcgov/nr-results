package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.Kind;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.SqlConstant;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class SqlConstantExtractorTest {

  /** Compiled into the test classes; its constant pool is what the extractor reads. */
  @SuppressWarnings("unused")
  static class Fixture {
    static final String TABLE = "the.opening";
    static final String FOLDED = "SELECT opening_id FROM " + TABLE + " WHERE opening_id = :id";
    static final String BLOCK = """
        UPDATE the.opening
           SET update_userid = :user
         WHERE opening_id = :id""";
    static final String PIECE = " AND opening_status_code = :status";
    static final String PROSE = "Select a value from the list.";

    String runtime(String table) {
      return "SELECT COUNT(*) FROM the." + table + " WHERE x = :x";
    }
  }

  @Test
  void readsFoldedConstantsTextBlocksFragmentsAndRecipes() throws IOException {
    List<SqlConstant> found;
    try (InputStream in = Fixture.class.getResourceAsStream("SqlConstantExtractorTest$Fixture.class")) {
      found = SqlConstantExtractor.scanClass(in.readAllBytes());
    }
    assertThat(found).extracting(SqlConstant::owner).containsOnly(SqlConstantExtractorTest.class.getName());
    assertThat(found).filteredOn(c -> c.kind() == Kind.STATEMENT).extracting(SqlConstant::sql)
        .contains("SELECT opening_id FROM the.opening WHERE opening_id = :id")
        .anyMatch(s -> s.startsWith("UPDATE the.opening\n"));
    assertThat(found).filteredOn(c -> c.kind() == Kind.FRAGMENT).extracting(SqlConstant::sql)
        .contains(" AND opening_status_code = :status");
    assertThat(found).filteredOn(c -> c.kind() == Kind.TEMPLATE).extracting(SqlConstant::sql)
        .contains("SELECT COUNT(*) FROM the.\u0001 WHERE x = :x");
    assertThat(found).extracting(SqlConstant::sql).doesNotContain("Select a value from the list.", "the.opening");
  }

  @Test
  void classifiesStatements() {
    assertThat(SqlConstantExtractor.classify("SELECT 1 FROM dual")).isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("  WITH x AS (SELECT 1 a FROM dual) SELECT a FROM x"))
        .isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("INSERT INTO the.t (a) VALUES (:a)")).isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("INSERT INTO the.t (a) SELECT a FROM the.u")).isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("UPDATE the.t SET a = 1")).isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("DELETE FROM the.t WHERE a = :a")).isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("MERGE INTO the.t USING dual ON (1 = 1) WHEN MATCHED THEN UPDATE SET a = 1"))
        .isEqualTo(Kind.STATEMENT);
    assertThat(SqlConstantExtractor.classify("SELECT a FROM the.t FOR UPDATE")).isEqualTo(Kind.STATEMENT);
  }

  @Test
  void classifiesFragmentsAndTemplates() {
    assertThat(SqlConstantExtractor.classify("SELECT a, b, c")).isEqualTo(Kind.FRAGMENT);
    assertThat(SqlConstantExtractor.classify("SELECT a FROM the.t WHERE")).isEqualTo(Kind.FRAGMENT);
    assertThat(SqlConstantExtractor.classify("SELECT a FROM (SELECT b FROM the.t")).isEqualTo(Kind.FRAGMENT);
    assertThat(SqlConstantExtractor.classify(" AND a = :a")).isEqualTo(Kind.FRAGMENT);
    assertThat(SqlConstantExtractor.classify(" ORDER BY a, b")).isEqualTo(Kind.FRAGMENT);
    assertThat(SqlConstantExtractor.classify(" LEFT OUTER JOIN the.t ON 1 = 1")).isEqualTo(Kind.FRAGMENT);
    assertThat(SqlConstantExtractor.classify("SELECT a FROM %s WHERE b = :b")).isEqualTo(Kind.TEMPLATE);
    assertThat(SqlConstantExtractor.classify("SELECT a FROM the.\u0001 WHERE b = :b")).isEqualTo(Kind.TEMPLATE);
  }

  @Test
  void ignoresProseAndNonSql() {
    assertThat(SqlConstantExtractor.classify("Select a value from the list.")).isNull();
    assertThat(SqlConstantExtractor.classify("Update the opening")).isNull();
    assertThat(SqlConstantExtractor.classify("And then")).isNull();
    assertThat(SqlConstantExtractor.classify("SELECT")).isNull();
    assertThat(SqlConstantExtractor.classify("results.lookup.codes")).isNull();
  }

  @Test
  void keywordsInsideLiteralsDoNotCount() {
    assertThat(SqlConstantExtractor.isComplete("SELECT 'FROM' a FROM dual")).isTrue();
    assertThat(SqlConstantExtractor.isComplete("SELECT 'x FROM y' a")).isFalse();
    assertThat(SqlConstantExtractor.isComplete("SELECT a FROM t WHERE b = 'AND'")).isTrue();
  }

  @Test
  void foldsNestedClassesIntoTheOuterOwner() {
    assertThat(SqlConstantExtractor.ownerName("a/b/Outer$Inner$1")).isEqualTo("a.b.Outer");
    assertThat(SqlConstantExtractor.ownerName("a/b/Top")).isEqualTo("a.b.Top");
  }
}
