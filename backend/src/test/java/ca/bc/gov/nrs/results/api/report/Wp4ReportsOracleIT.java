package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP4 reports filled end to end on TEST through the engine (prompt conversion, compile, fill, export):
 * RDD009-PDF/-CSV, RDD011, ISSAWM01, ISSAWM01_PDF/_CSV. Row-level parity with the legacy procedures is
 * {@code parity.Wp4ReportParityOracleIT}.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp4ReportsOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp4</pre>
 */
class Wp4ReportsOracleIT extends ReportOracleITSupport {

  @Test
  void rdd009PdfAndCsv() {
    Map<String, Object> prompts = Map.of("p_org_unit_no", "1829", "p_comments_ind", "Y", "p_RDD009_order_by_data", "3");
    pdf("RDD009-PDF", prompts);
    String csv = csv("RDD009-CSV", prompts);
    assertThat(csv.lines()).hasSizeGreaterThan(1);
    // -All- (-1) and Both (B): every org unit / both indicators (legacy failed / returned nothing)
    pdf("RDD009-PDF", Map.of("p_org_unit_no", "-1", "p_fsp_id", "1924", "p_default_district_standards_ind", "B",
        "p_RDD009_order_by_data", "1"));
  }

  @Test
  void rdd011Csv() {
    String csv = csv("RDD011", Map.of("pm_silv_milestone_type_code", List.of("RG", "FG"), "pm_org_unit", List.of("-1"),
        "pm_zone", List.of("CWH"), "p_milestone_due_from_date", "1990-01-01"));
    assertThat(csv.lines()).hasSizeGreaterThan(1);
    // management-unit key (a "||" expression as the IN column) bound through the engine
    String mu = csv("RDD011", Map.of("pm_silv_milestone_type_code", List.of("RG", "FG", "PH"),
        "pm_management_unit", List.of("38-U")));
    assertThat(mu).contains("A49653").doesNotContain("W1617");
  }

  @Test
  void issawm01RegenFreeGrowAssessmentCsvAndPdf() {
    Map<String, Object> prompts = Map.of("p_silv_milestone_type_code", "RG", "pm_org_unit", List.of("1910"),
        "pm_open_category", List.of("*"), "p_declared_ind", "B");
    String csv = csv("ISSAWM01_CSV", prompts);
    assertThat(csv.lines()).hasSizeGreaterThan(1);
    pdf("ISSAWM01_PDF", prompts);
    pdf("ISSAWM01_PDF", Map.of("p_silv_milestone_type_code", "FG", "pm_district", List.of("1619")));
    String mu = csv("ISSAWM01_CSV", Map.of("p_silv_milestone_type_code", "RG", "pm_management_unit", List.of("38-U")));
    assertThat(mu).contains("A49653").doesNotContain("W1617");
  }

  @Test
  void issawm01RegenFreeGrowPdf() {
    pdf("ISSAWM01", Map.of("p_silv_milestone_type_code", "RG", "pm_org_unit", List.of("-1"),
        "p_due_start_year_C", "2000-01-01", "p_due_end_year_C", "2030-12-31"));
    pdf("ISSAWM01", Map.of("p_silv_milestone_type_code", "FG", "p_declare_ind", "Y"));
  }
}
