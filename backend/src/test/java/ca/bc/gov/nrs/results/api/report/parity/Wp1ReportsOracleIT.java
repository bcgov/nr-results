package ca.bc.gov.nrs.results.api.report.parity;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.maps.Map336Dao;
import ca.bc.gov.nrs.results.api.maps.MapGeoDao;
import ca.bc.gov.nrs.results.api.report.ReportFile;
import ca.bc.gov.nrs.results.api.report.ReportOracleITSupport;
import ca.bc.gov.nrs.results.api.report.ReportService;
import ca.bc.gov.nrs.results.api.report.map.ReportMapRenderer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * WP1 reports filled end to end on TEST (PDF / CSV written to target/reports-it/), including the
 * Opening Details report with its live maps (the rendered map PNGs are written beside it).
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp1ReportsOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp1</pre>
 */
class Wp1ReportsOracleIT extends ReportOracleITSupport {

  private ReportMapRenderer renderer() {
    NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(dataSource);
    return new ReportMapRenderer(new MapGeoDao(jdbc), new Map336Dao(jdbc), ReportMapRenderer.DEFAULT_BASEMAP_URL, 4000);
  }

  @Override
  protected ReportService service() {
    ReportService s = super.service();
    s.setMapRenderer(renderer());
    return s;
  }

  private static Path out() throws Exception {
    return Files.createDirectories(Path.of(System.getProperty("results.it.out", "target"), "reports-it"));
  }

  @Test
  void pasSummary() {
    pdf("RSLTRPT_RSLT_PAS_SUMMARY", Map.of("P_DISTURB_START_FROM", "2000-01-01", "P_DISTURB_START_TO", "2004-12-31"));
  }

  @Test
  void wildlifeTreeRetention() {
    Map<String, Object> p = Map.of("pm_tso", List.of("*"), "pm_org_unit", List.of("21", "50"),
        "P_DISTURB_END_FROM", "2003-01-01", "P_DISTURB_END_TO", "2003-12-31", "P_WTR", "20");
    pdf("RSLTRPT_RSLT_WLDLF_TREE_RTN1A", p);
    String csv = csv("RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV", p);
    assertThat(csv.lines().count()).isGreaterThan(1);
  }

  /** As RESULTS301's button: only the opening id (and p_dist_num, ignored); the indicators take their defaults. */
  @Test
  void openingDetailsAsResults301() throws Exception {
    for (String id : List.of("4662", "1567635")) {
      ReportFile f = pdf("opening_summary_4", Map.of("p_opening_id", id, "p_dist_num", "1619"));
      Files.write(out().resolve("opening_summary_4-" + id + ".pdf"), f.content());
    }
  }

  @Test
  void openingDetailsAllSections() throws Exception {
    ReportFile f = pdf("opening_summary_4", Map.of("p_opening_id", "1000880", "p_comments_ind", "Y", "p_map_image_ind", "Y",
        "p_atu_details", "Y"));
    Files.write(out().resolve("opening_summary_4-1000880-all.pdf"), f.content());
  }

  @Test
  void liveMapPngs() throws Exception {
    ReportMapRenderer r = renderer();
    Map<String, String> maps = Map.of("4662-site-plan", "SITE_PLAN", "4662-forest-cover", "FOREST_COVER",
        "1000880-site-plan", "SITE_PLAN");
    for (var e : maps.entrySet()) {
      String opening = e.getKey().substring(0, e.getKey().indexOf('-'));
      byte[] png = r.png(opening, e.getValue());
      assertThat(png).as(e.getKey()).isNotNull();
      Files.write(out().resolve("map-" + e.getKey() + ".png"), png);
    }
  }
}
