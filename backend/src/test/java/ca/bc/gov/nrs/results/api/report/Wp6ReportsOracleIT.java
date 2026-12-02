package ca.bc.gov.nrs.results.api.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * WP6 reports filled end to end through the engine (prompt conversion, compile, subreports, images,
 * PDF/CSV export) on TEST. Row-level parity with the legacy procedures is
 * {@code parity/Wp6ReportParityOracleIT}.
 *
 * <pre>DATABASE_HOST=... RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Wp6ReportsOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-wp6</pre>
 */
class Wp6ReportsOracleIT extends ReportOracleITSupport {

  @Test
  void ssuModDetailPdf() {
    pdf("RSLTRPT_SSU_MOD_DETAIL", Map.of("pm_org_unit", List.of("1823", "1832"), "P_EVENT_FROM", "2015-01-01",
        "P_EVENT_TO", "2016-12-31", "pm_audit_action_code", List.of("*")));
  }

  @Test
  void ssuModDetailCsv() {
    String csv = csv("RSLTRPT_SSU_MOD_DETAIL_CSV", Map.of("P_EVENT_FROM", "2015-01-01", "P_EVENT_TO", "2016-12-31",
        "P_OPEN_CATEGORY", "*", "P_STATUS", "*", "P_AUDIT_ACTION_CODE", "AMD"));
    assertThat(csv.lines().count()).isGreaterThan(1);
    assertThat(csv).contains("AMD");
  }

  @Test
  void ssuModSummaryPdfWithComments() {
    pdf("RSLTRPT_SSU_MOD_SUMMARY", Map.of("P_EVENT_FROM", "2015-01-01", "P_EVENT_TO", "2016-12-31",
        "pm_opening_status", List.of("APP"), "P_AUDIT_ACTION_CODE", "*", "P_RATIONALE_YN", "Y"));
  }

  @Test
  void ssuModSummaryCsv() {
    String csv = csv("RSLTRPT_SSU_MOD_SUMMARY_CSV", Map.of("pm_org_unit", List.of("-1"), "P_EVENT_FROM", "2015-01-01",
        "P_EVENT_TO", "2016-12-31", "P_AUDIT_ACTION_CODE", "*", "P_RATIONALE_YN", "Y"));
    assertThat(csv.lines().count()).isGreaterThan(1);
    assertThat(csv.lines().findFirst().orElseThrow()).endsWith("LOGON_USERID,RATIONALE");
    // with comments: opening 1015022 has SU rationales in this range
    String comments = csv("RSLTRPT_SSU_MOD_SUMMARY_CSV", Map.of("p_opening_id", "1015022", "P_EVENT_FROM", "2008-01-01",
        "P_EVENT_TO", "2026-12-31", "P_AUDIT_ACTION_CODE", "*", "P_RATIONALE_YN", "Y"));
    assertThat(comments.lines().skip(1)).anyMatch(l -> !l.endsWith(","));
  }

  @Test
  void amendStatusPdf() {
    pdf("RSLTRPT_RSLT_AMEND_STATUS", Map.of("pm_tso", List.of("*"), "pm_audit_action_code", List.of("AMD", "VAR"),
        "P_APPROVED_IND", "B", "P_SUBMITTED_FROM", "2015-01-01", "P_SUBMITTED_TO", "2015-12-31"));
  }

  @Test
  void amendStatusClientLocationAlone() {
    pdf("RSLTRPT_RSLT_AMEND_STATUS", Map.of("pm_tso", List.of("*"), "pm_audit_action_code", List.of("SUB"),
        "p_client_locn", "26", "P_SUBMITTED_FROM", "2012-01-01", "P_SUBMITTED_TO", "2013-12-31"));
  }

  @Test
  void amendStatusDefaultsApprovedIndicator() {
    // P_APPROVED_IND left out: report.json's legacy default "B"
    pdf("RSLTRPT_RSLT_AMEND_STATUS", Map.of("pm_tso", List.of("TST"), "pm_audit_action_code", List.of("*")));
  }
}
