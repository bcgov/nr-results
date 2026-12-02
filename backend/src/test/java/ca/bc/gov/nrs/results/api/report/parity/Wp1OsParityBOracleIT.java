package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * WP1 parity, opening_summary_4 subreports group B: milestones (FORHTH), ecology (FORHTH_02), stocking
 * standards (FORHTH_03), SSU comments, denudations (FORHTH_04) and land status (Mltenr_01). Each legacy
 * procedure (the reference, called here only) against the ported JRXML's plain SQL on TEST. Skipped unless
 * RESULTS_IT_DB=true. The JRXML folder defaults to the application's report folder; -Dwp1.os4.dir points it
 * at another folder (absolute path).
 */
class Wp1OsParityBOracleIT extends ReportOracleITSupport {

  static final Map<String, String> UNITS = new LinkedHashMap<>();

  static {
    UNITS.put("Opening_Summary_FORHTH", "RSLTRPT_OPENING_SUM_MLSTNS_JR");
    UNITS.put("Opening_Summary_FORHTH_02", "RSLTRPT_OPENING_SUM_ECOLOGY_JR");
    UNITS.put("Opening_Summary_FORHTH_03", "RSLTRPT_OPENING_SUM_STOCK_JR");
    UNITS.put("Opening_Summary_SSU_Comments", "RSLTRPT_OPENING_SUM_CMT_SSU_JR");
    UNITS.put("Opening_Summary_FORHTH_04", "RSLTRPT_OPENING_SUM_DENUDE_JR");
    UNITS.put("Opening_Summary_Mltenr_01", "RSLTRPT_OPENING_SUM_LNDSTT_JR");
  }

  /** Milestones, SSU comments, DN ATUs without cut block, many land statuses, SR attachments, no-regen SUs. */
  static final List<Long> OPENINGS = List.of(1001570L, 1000880L, 113959L, 1511272L, 1514830L, 1007458L, 84599L, 102416L);

  private static String jrxml(String unit) {
    String dir = System.getProperty("wp1.os4.dir");
    return dir == null ? "reports/results/opening_summary_4/" + unit + ".jrxml" : dir + "/" + unit + ".jrxml";
  }

  @Test
  void subreportsMatchTheirProcedures() throws Exception {
    List<String> failures = new ArrayList<>();
    try (Connection c = dataSource.getConnection()) {
      for (Map.Entry<String, String> u : UNITS.entrySet()) {
        for (long id : OPENINGS) {
          var legacy = Wp1Parity.legacy(c, u.getValue(), id);
          var neu = Wp1Parity.jrxml(c, jrxml(u.getKey()), Map.of("p_opening_id", String.valueOf(id)));
          Wp1Parity.Outcome o = Wp1Parity.compare(u.getKey() + " opening " + id, legacy, neu, Set.of());
          System.out.println(o);
          if (!o.pass() || !o.sameOrder() && !u.getKey().equals("Opening_Summary_FORHTH")) failures.add(o.toString());
        }
      }
    }
    assertThat(failures).isEmpty();
  }
}
