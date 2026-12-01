package ca.bc.gov.nrs.results.api.search.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Date;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The SQL reproduces RESULTS_105_ACTIVITY_SEARCH.GET's clauses (V9.00784), including its quirks. */
class ActivitySearchDaoTest {

  /** Mutable builder over the criteria record. */
  private static final class C {
    Long orgUnit;
    String zone = "", client = "", locn = "", base = "", technique = "", method = "", projectId = "", status = "B",
        resultsInd = "R", p1 = "", p2 = "", p3 = "", p4 = "", licence = "", openingId = "", licOpening = "", cp = "",
        mark = "", fund = "", block = "", fia = "", category = "", sort = "O";
    boolean userClient, viewable;
    Long year, project;
    LocalDate from, to;

    ActivitySearchDao.Criteria build() {
      return new ActivitySearchDao.Criteria(orgUnit, zone, client, locn, userClient, base, technique, method,
          projectId, year, from, to, status, resultsInd, p1, p2, p3, p4, licence, openingId, licOpening, cp, mark,
          fund, block, fia, category, viewable, project, sort);
    }

    String sql() {
      return ActivitySearchDao.build(build()).sql();
    }
  }

  @Test
  void plainSearchJoinsOnlyPrimeLicence() {
    C c = new C();
    c.openingId = "42";
    String sql = c.sql();
    assertThat(sql).contains("prime.opening_prime_licence_ind = 'Y'").contains("atu.opening_id = :openingId")
        .contains("LPAD(op.mapsheet_square,3,0)||' '||op.mapsheet_quad||'.'||op.mapsheet_sub_quad")
        .doesNotContain("cut_block_open_admin cboa").doesNotContain("forest_file_client").doesNotContain("UNION")
        .contains("atu.results_ind = 'Y'");
    // The opening id binds as text, as the package quoted it.
    assertThat(ActivitySearchDao.build(c.build()).params().getValue("openingId")).isEqualTo("42");
  }

  @Test
  void tenureCriteriaJoinAnyCboaRow() {
    C c = new C();
    c.licence = "A1";
    c.mark = "TM";
    c.cp = "1";
    c.block = "B";
    var q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("the.cut_block_open_admin cboa").doesNotContain("forest_file_client")
        .contains("cboa.forest_file_id LIKE :licenseNo").contains("cboa.timber_mark LIKE :timberMark")
        .contains("cboa.cutting_permit_id = :cp").contains("cboa.cut_block_id = :cutBlockId");
    assertThat(q.params().getValue("licenseNo")).isEqualTo("%A1%");   // contains
    assertThat(q.params().getValue("timberMark")).isEqualTo("TM%");   // prefix
  }

  @Test
  void clientSearchJoinsClientTablesAndFiltersAfterTheUnion() {
    C c = new C();
    c.client = "00012345";
    c.locn = "00";
    c.category = "FTML";
    c.viewable = true;
    c.licence = "A1";
    String sql = c.sql();
    int union = sql.indexOf(" UNION ");
    String main = sql.substring(0, union);
    String other = sql.substring(union);
    assertThat(main).contains("forest_file_client ffca")
        .contains("COALESCE(cbcr.client_number, cbco.client_number, ffca.client_number) = :client")
        .contains("COALESCE(cbcr.client_locn_code, cbco.client_locn_code, ffca.client_locn_code) = :locn")
        .contains("op.open_category_code = :category");
    // Quirk: the viewable-category union ignores the client and category.
    assertThat(other).contains("open_viewable_category").contains("forest_file_client ffca")
        .doesNotContain(":client").doesNotContain(":locn").doesNotContain(":category")
        .contains("cboa.forest_file_id LIKE :licenseNo");
  }

  @Test
  void userClientAloneSelectsTheClientJoins() {
    C c = new C();
    c.userClient = true;
    c.client = "00012345";
    assertThat(c.sql()).contains("cut_block_client cbcr").contains(":client");
  }

  @Test
  void orgUnitAndAdminZone() {
    C c = new C();
    c.zone = "Z1";
    assertThat(c.sql()).doesNotContain(":adminZone");   // zone only applies with an org unit
    c.orgUnit = 1817L;
    assertThat(c.sql()).contains("op.admin_district_no = :orgUnit AND atu.org_unit_no = :orgUnit")
        .contains("op.dist_admin_zone = :adminZone");
  }

  @Test
  void techniqueAndMethodUseActualOrPlannedCodes() {
    C c = new C();
    c.base = "PL";
    c.technique = "CA";
    c.method = "HAND";
    assertThat(c.sql()).contains("atu.silv_base_code = :base")
        .contains("((atu.results_ind = 'Y' AND atu.silv_technique_code = :technique)"
            + " OR (atu.results_ind <> 'Y' AND atu.plan_silv_technique_code = :technique))")
        .contains("((atu.results_ind = 'Y' AND atu.silv_method_code = :method)"
            + " OR (atu.results_ind <> 'Y' AND atu.plan_silv_method_code = :method))");
  }

  @Test
  void dateRangeFollowsResultsIndicatorAndDefaultsTheMissingEnd() {
    C c = new C();
    c.from = LocalDate.of(2024, 1, 1);
    var q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("atu.atu_completion_date BETWEEN :dateFrom AND :dateTo")
        .doesNotContain("atu.planned_date BETWEEN").contains("atu.results_ind = 'Y'");
    assertThat(q.params().getValue("dateTo")).isEqualTo(Date.valueOf(LocalDate.of(9999, 12, 31)));

    c.resultsInd = "P";
    c.from = null;
    c.to = LocalDate.of(2024, 1, 1);
    q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("atu.planned_date BETWEEN :dateFrom AND :dateTo").contains("atu.results_ind = 'N'");
    assertThat(q.params().getValue("dateFrom")).isEqualTo(Date.valueOf(LocalDate.of(1900, 1, 1)));

    c.resultsInd = "B";
    assertThat(c.sql()).contains("(atu.atu_completion_date BETWEEN :dateFrom AND :dateTo"
        + " OR atu.planned_date BETWEEN :dateFrom AND :dateTo)").doesNotContain("atu.results_ind = '");
  }

  @Test
  void activityStatus() {
    C c = new C();
    c.status = "U";
    assertThat(c.sql()).contains("atu.silviculture_project_id IS NULL");
    c.status = "A";
    assertThat(c.sql()).contains("atu.silviculture_project_id IS NOT NULL");
    c.status = "B";
    assertThat(c.sql()).doesNotContain("atu.silviculture_project_id IS");
  }

  @Test
  void openingPartsAreParsedAsThePackageDid() {
    C c = new C();
    c.p1 = " 82A";
    c.p2 = "007";
    c.p3 = "1.2";
    c.p4 = "  12";
    var q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("op.mapsheet_grid = LPAD(:grid, 3) AND op.mapsheet_letter = :letter")
        .contains("op.mapsheet_square = :square")
        .contains("op.mapsheet_quad = :quad AND op.mapsheet_sub_quad = :subQuad")
        .contains("TRIM(op.opening_number) = TRIM(LPAD(:openingNumber, 4))");
    assertThat(q.params().getValue("grid")).isEqualTo(" 82");
    assertThat(q.params().getValue("letter")).isEqualTo("A");
    assertThat(q.params().getValue("quad")).isEqualTo("1");
    assertThat(q.params().getValue("subQuad")).isEqualTo("2");
  }

  @Test
  void licenseeOpeningIdIsCaseSensitiveContains() {
    C c = new C();
    c.licOpening = "ABC";
    var q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("op.licensee_opening_id LIKE :licenseeOpeningId").doesNotContain("UPPER(op.licensee");
    assertThat(q.params().getValue("licenseeOpeningId")).isEqualTo("%ABC%");
  }

  @Test
  void fundSourceAndIntraAgencyNumber() {
    C c = new C();
    c.fund = "BCT";
    c.fia = "012";
    var q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("atu.silv_fund_srce_code = :fundSource").contains("atu.fia_project_id = :fiaProjectId");
    assertThat(q.params().getValue("fiaProjectId")).isEqualTo("012");   // VARCHAR2 column, compared as text
  }

  @Test
  void projectIdIsDecomposed() {
    C c = new C();
    c.projectId = "PL2006DAB0004";
    c.year = 2006L;
    var q = ActivitySearchDao.build(c.build());
    assertThat(q.sql()).contains("p.silv_base_code = :projBase AND p.fiscal_year = :projYear"
        + " AND po.org_unit_code = :projOrg AND p.project_sequence = :projSeq");
    assertThat(q.params().getValue("projBase")).isEqualTo("PL");
    assertThat(q.params().getValue("projYear")).isEqualTo(2006L);
    assertThat(q.params().getValue("projOrg")).isEqualTo("DAB");
    assertThat(q.params().getValue("projSeq")).isEqualTo("0004");

    c.projectId = "PL2006";   // passes the validator; missing pieces compare with NULL
    q = ActivitySearchDao.build(c.build());
    assertThat(q.params().getValue("projOrg")).isNull();
    assertThat(q.params().getValue("projSeq")).isNull();
  }

  @Test
  void selectModeHidesThisProjectAndActiveOrCompleteProjects() {
    C c = new C();
    c.project = 77L;
    assertThat(c.sql()).contains("(atu.silviculture_project_id != :silvProjectId OR atu.silviculture_project_id IS NULL)")
        .contains("(p.silv_project_status_code NOT IN ('ACT','COM') OR p.silviculture_project_id IS NULL)");
  }

  @Test
  void sortIsOpeningOrLicence() {
    assertThat(ActivitySearchDao.orderBy("O")).startsWith("opening_disp");
    assertThat(ActivitySearchDao.orderBy("L")).startsWith("forest_file_id");
    assertThat(ActivitySearchDao.orderBy("")).startsWith("forest_file_id");   // legacy ELSE ORDER BY 2
  }

  @Test
  void projectIdIsBuiltOnlyWhenComplete() {
    assertThat(new C().sql()).contains("CASE WHEN p.silv_base_code IS NOT NULL AND p.fiscal_year IS NOT NULL"
        + " AND po.org_unit_code IS NOT NULL AND p.project_sequence IS NOT NULL");
  }
}
