package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * WP1 parity for the opening_summary_4 subreports Admin_01, Opening_Comments, SMS_Comments, Mltenr,
 * SP_SUM and Attach: each legacy RSLTRPT_OPENING_SUM_*_JR procedure (the reference, test code only)
 * against the ported JRXML's plain SQL for the same openings on TEST. Skipped unless
 * RESULTS_IT_DB=true. The JRXMLs are read from {@code -Dwp1.os4.dir} (default: the application's
 * reports/results/opening_summary_4 folder on the classpath).
 */
class Wp1OsParityAOracleIT extends ReportOracleITSupport {

  /** Openings with: SMS comments, attachments, 9 tenures, 39 amendments, TSB link, 'A'-only client, opening comments, plain. */
  static final List<String> OPENINGS = List.of("1007458", "1010962", "1002800", "1063560", "-292210000", "-654640000",
      "-226030000", "1001570", "1000880");

  static final Map<String, String> UNITS = Map.of(
      "Opening_Summary_Admin_01", "RSLTRPT_OPENING_SUM_ADMIN_JR",
      "Opening_Summary_Opening_Comments", "RSLTRPT_OPENING_SUM_CMT_OP_JR",
      "Opening_Summary_SMS_Comments", "RSLTRPT_OPENING_SUM_CMT_SMS_JR",
      "Opening_Summary_Mltenr", "RSLTRPT_OPENING_SUM_MLTENR_JR",
      "Opening_Summary_SP_SUM", "RSLTRPT_OPENING_SUM_SP_SUM_JR",
      "Opening_Summary_Attach", "RSLTRPT_OPENING_SUM_ATTACH_JR");

  static String path(String file) {
    String dir = System.getProperty("wp1.os4.dir");
    return dir == null ? "reports/results/opening_summary_4/" + file + ".jrxml" : dir + "/" + file + ".jrxml";
  }

  @Test
  void subreportsMatchTheLegacyProcedures() throws Exception {
    List<String> failures = new ArrayList<>();
    int rows = 0;
    try (Connection c = dataSource.getConnection()) {
      for (var unit : new java.util.TreeMap<>(UNITS).entrySet()) {
        for (String id : OPENINGS) {
          var legacy = Wp1Parity.legacy(c, unit.getValue(), new BigDecimal(id));
          var neu = Wp1Parity.jrxml(c, path(unit.getKey()), Map.of("p_opening_id", id));
          rows += legacy.size();
          // OPENING_ATTACHMENT.ATTACHMENT_DATA was dropped (nr-mof-db V202610091457.37, content moved to object
          // storage): the size can't come from the database any more, see the Attach JRXML comment.
          Set<String> ignore = unit.getKey().equals("Opening_Summary_Attach") ? Set.of("FILE_SIZE") : Set.of();
          if (!ignore.isEmpty() && !legacy.isEmpty()) System.out.println("WP1 legacy FILE_SIZE sample: " + legacy.get(0).get("FILE_SIZE"));
          var o = Wp1Parity.compare(unit.getKey() + " opening " + id, legacy, neu, ignore);
          System.out.println(o);
          if (!o.pass() || !o.sameOrder()) failures.add(o.toString());
        }
      }
    }
    assertThat(rows).as("legacy rows over all cases").isPositive();
    assertThat(failures).isEmpty();
  }
}
