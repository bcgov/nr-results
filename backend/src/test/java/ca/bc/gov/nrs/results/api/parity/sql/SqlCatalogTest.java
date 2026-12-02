package ca.bc.gov.nrs.results.api.parity.sql;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.sql.DynamicSqlDriver.Issued;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCatalog.Entry;
import ca.bc.gov.nrs.results.api.parity.sql.SqlCatalog.Source;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.Kind;
import ca.bc.gov.nrs.results.api.parity.sql.SqlConstantExtractor.SqlConstant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SqlCatalogTest {

  @Test
  void keepsStaticStatementsOnceAndAddsDynamicOnes() {
    List<SqlConstant> constants = List.of(
        new SqlConstant("A", "SELECT a FROM the.t WHERE b = :b", Kind.STATEMENT),
        new SqlConstant("A", " AND c = :c", Kind.FRAGMENT),
        new SqlConstant("B", "SELECT x FROM the.\u0001 WHERE y IN (:ys)", Kind.TEMPLATE));
    List<Issued> issued = List.of(
        new Issued("A", "SELECT a FROM the.t WHERE b = ?"),
        new Issued("A", "SELECT a FROM the.t WHERE b = ? AND c = ?"));

    SqlCatalog c = SqlCatalog.assemble(constants, issued, List.of("note"));

    assertThat(c.statements()).containsExactly(
        new Entry("A", Source.STATIC, "SELECT a FROM the.t WHERE b = :b"),
        new Entry("A", Source.DYNAMIC, "SELECT a FROM the.t WHERE b = ? AND c = ?"));
    assertThat(c.fragments()).hasSize(2);
    assertThat(c.uncovered()).extracting(SqlConstant::owner).containsExactly("B");
    assertThat(c.fragmentOwners()).containsEntry("A", 1).containsEntry("B", 1);
    assertThat(c.driverProblems()).containsExactly("note");
  }

  @Test
  void coverageComparesWordsNotBindsOrPunctuation() {
    List<String> recorded = List.of(SqlCatalog.words(
        "INSERT INTO the.layer (id, code, a, b) VALUES (?, ?, ?, ?)"),
        SqlCatalog.words("SELECT x FROM the.opening WHERE y IN (?, ?) AND z = ?"));
    assertThat(SqlCatalog.covered("INSERT INTO the.layer (id, code, \u0001) VALUES (:id, :code, :\u0001)", recorded))
        .isTrue();
    assertThat(SqlCatalog.covered("SELECT x FROM the.\u0001 WHERE y IN (:ys)", recorded)).isTrue();
    assertThat(SqlCatalog.covered(" AND w = :w AND v = :v", recorded)).isFalse();
    // Pieces under three words carry no signal and are ignored.
    assertThat(SqlCatalog.covered(" AND q", recorded)).isTrue();
  }

  @Test
  void normalisesBindsForDeduplication() {
    assertThat(SqlCatalog.normalize("select a\n  from t where b in (:bs) and c = :c"))
        .isEqualTo(SqlCatalog.normalize("SELECT a FROM t WHERE b IN (?, ?, ?) AND c = ?"));
  }

  @Test
  void buildsTheCatalogOfTheBackendWithoutADatabase() {
    SqlCatalog c = SqlCatalog.build(SqlCatalog.mainClasses());

    assertThat(c.statements()).hasSizeGreaterThan(1000);
    assertThat(c.statements()).filteredOn(e -> e.source() == Source.DYNAMIC).hasSizeGreaterThan(200);
    assertThat(c.statements()).extracting(Entry::owner).doesNotContain("?")
        .allMatch(o -> o.startsWith("ca.bc.gov.nrs.results.api.") && !o.contains(".parity."));
    // The named builders are covered by the samples.
    assertThat(c.statements()).extracting(Entry::owner).contains(
        "ca.bc.gov.nrs.results.api.inbox.Inbox201Dao",
        "ca.bc.gov.nrs.results.api.projects.Proj520Query",
        "ca.bc.gov.nrs.results.api.search.opening.OpeningSearchDao");
  }
}
