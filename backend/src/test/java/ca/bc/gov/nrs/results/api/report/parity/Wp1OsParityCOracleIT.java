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
 * WP1 parity, opening_summary_4 subreports FORHTH_05 (ATUSUM), ATU_Details (ATU_DTL), ATU_Comments
 * (CMT_ATU), FORHTH_07 (FORHTH) and FORHTH_08 (FORCOV): the legacy procedure (reference only) vs the
 * JRXML's SQL for openings that exercise ATU comments, SPAR requests, silviculture projects,
 * forest health, non-mapped areas and DS species. Skipped unless RESULTS_IT_DB=true.
 * {@code -Dwp1.os4.dir=<dir>} reads the JRXMLs from a folder instead of the classpath.
 */
class Wp1OsParityCOracleIT extends ReportOracleITSupport {

  static final List<String> OPENINGS = List.of("1001570", "1001383", "-548020000", "18991", "90551", "1004371",
      "6093", "-570830000", "-255160000", "102416", "4662");

  static final Map<String, String> UNITS = Map.of(
      "Opening_Summary_FORHTH_05", "RSLTRPT_OPENING_SUM_ATUSUM_JR",
      "Opening_Summary_ATU_Details", "RSLTRPT_OPENING_SUM_ATU_DTL_JR",
      "Opening_Summary_ATU_Comments", "RSLTRPT_OPENING_SUM_CMT_ATU_JR",
      "Opening_Summary_FORHTH_07", "RSLTRPT_OPENING_SUM_FORHTH_JR",
      "Opening_Summary_FORHTH_08", "RSLTRPT_OPENING_SUM_FORCOV_JR");

  static String jrxml(String name) {
    String dir = System.getProperty("wp1.os4.dir");
    return dir != null ? dir + "/" + name + ".jrxml" : "reports/results/opening_summary_4/" + name + ".jrxml";
  }

  @Test
  void subreportsMatchLegacy() throws Exception {
    List<String> failures = new ArrayList<>();
    try (Connection c = dataSource.getConnection()) {
      for (var unit : new java.util.TreeMap<>(UNITS).entrySet()) {
        for (String id : OPENINGS) {
          var legacy = Wp1Parity.legacy(c, unit.getValue(), new BigDecimal(id));
          var neu = Wp1Parity.jrxml(c, jrxml(unit.getKey()), Map.of("p_opening_id", id));
          boolean atuSum = unit.getKey().equals("Opening_Summary_FORHTH_05");
          // WP1 round 2 fix: ATU_MAP_IMAGE_IND is 'Y' when the ATU has a map (image or geometry), not "more than one image"
          var o = Wp1Parity.compare(unit.getKey() + " opening " + id, legacy, neu, atuSum ? Set.of("ATU_MAP_IMAGE_IND") : Set.of());
          if (atuSum) checkAtuMapInd(c, neu);
          System.out.println(o);
          if (!o.pass()) failures.add(o.toString());
        }
      }
    }
    assertThat(failures).isEmpty();
  }

  /** The fixed ATU map indicator against an independent count (image or ACTIVITY_TREATMENT_GEOMETRY). */
  private static void checkAtuMapInd(Connection c, List<Map<String, String>> rows) throws Exception {
    int y = 0;
    for (Map<String, String> r : rows) {
      try (var ps = c.prepareStatement("SELECT CASE WHEN (SELECT COUNT(*) FROM the.activity_tu_map_image m WHERE m.activity_treatment_unit_id = ?)"
          + " + (SELECT COUNT(*) FROM the.activity_treatment_geometry g WHERE g.activity_treatment_unit_id = ?) > 0 THEN 'Y' ELSE 'N' END FROM dual")) {
        ps.setString(1, r.get("ATU_ID"));
        ps.setString(2, r.get("ATU_ID"));
        try (var rs = ps.executeQuery()) {
          rs.next();
          assertThat(r.get("ATU_MAP_IMAGE_IND")).as("ATU " + r.get("ATU_ID")).isEqualTo(rs.getString(1));
          if ("Y".equals(rs.getString(1))) y++;
        }
      }
    }
    System.out.println("WP1 PARITY ATU map indicator (fixed): " + rows.size() + " ATU rows, " + y + " 'Y'");
  }

  /** WP1 round 2 fix: a blank opening id no longer lists every ATU in the database. */
  @Test
  void atuDetailsBlankOpeningIsEmpty() throws Exception {
    try (Connection c = dataSource.getConnection()) {
      var neu = new java.util.HashMap<String, Object>();
      neu.put("p_opening_id", null);
      assertThat(Wp1Parity.jrxml(c, jrxml("Opening_Summary_ATU_Details"), neu)).isEmpty();
    }
  }
}
