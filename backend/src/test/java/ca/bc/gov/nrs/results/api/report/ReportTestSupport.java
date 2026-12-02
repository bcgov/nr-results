package ca.bc.gov.nrs.results.api.report;

import java.nio.file.Path;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;

/** A ReportService over an in-memory H2 database (Oracle mode) for unit tests. */
final class ReportTestSupport {

  private ReportTestSupport() {}

  static DataSource h2() {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:reports-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1;MODE=Oracle");
    ds.setUser("sa");
    return ds;
  }

  static ReportService service(ReportCatalog catalog, Path workDir) {
    return new ReportService(catalog, h2(), workDir.toString(), 2, 5, 30, false, "https://mapview.example/?a=1");
  }
}
