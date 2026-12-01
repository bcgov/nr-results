package ca.bc.gov.nrs.results.api.search.stdunit;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.sql.Date;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The SQL reproduces RESULTS_110_STD_UNIT_SRCH.GET's clauses (V9.00787), including its quirks. */
class StandardsUnitSearchDaoTest {

  private static final BecFields NO_BEC = new BecFields("", "", "", "", "", "", "");

  /** A criteria builder with every value blank. */
  private static final class C {
    Long orgUnitNo;
    String client = "";
    String locn = "";
    String userClient = "";
    String p1 = "";
    String p2 = "";
    String p3 = "";
    String p4 = "";
    String licence = "";
    Long openingId;
    String licenseeOpeningId = "";
    String cp = "";
    String timberMark = "";
    String block = "";
    String category = "";
    Long standardsId;
    BecFields bec = NO_BEC;
    String dateType = "";
    LocalDate from = LocalDate.of(2024, 1, 1);
    LocalDate to = LocalDate.of(2024, 12, 31);
    boolean viewable;
    String sort = "O";

    StandardsUnitSearchDao.Criteria build() {
      return new StandardsUnitSearchDao.Criteria(orgUnitNo, client, locn, userClient, p1, p2, p3, p4, licence,
          openingId, licenseeOpeningId, cp, timberMark, block, category, standardsId, bec, dateType, from, to,
          viewable, sort);
    }

    StandardsUnitSearchDao.Query query() {
      return StandardsUnitSearchDao.build(build());
    }
  }

  @Test
  void baseQueryJoinsPrimeLicenceLayersAndMilestones() {
    C c = new C();
    c.p1 = "93A";
    String sql = c.query().sql();
    assertThat(sql).contains("prime.opening_prime_licence_ind = 'Y'")
        .contains("su.stocking_standard_unit_id = sl.stocking_standard_unit_id(+)")
        .contains("fg.silv_milestone_type_code(+) = 'FG'").contains("rg.silv_milestone_type_code(+) = 'RG'")
        // RESULTS_PREFERRED_SPECIES_PAIR as SQL: the layer's first two preferred species.
        .contains("sls.stocking_layer_id = sl.stocking_layer_id AND sls.preferred_ind = 'Y' AND ROWNUM <= 2) p)"
            + " silv_tree_species_cd")
        .doesNotContain("results_preferred_species_pair")
        .doesNotContain("cut_block_open_admin cboa").doesNotContain("stocking_ecology")
        .doesNotContain("UNION");
  }

  @Test
  void openingPartsAreParsedAsResultsParseOpenings() {
    C c = new C();
    c.p1 = "93A";
    c.p2 = "012";
    c.p3 = "1.2";
    c.p4 = "34";
    StandardsUnitSearchDao.Query q = c.query();
    assertThat(q.sql()).contains("op.mapsheet_grid = LPAD(:grid, 3) AND op.mapsheet_letter = :letter")
        .contains("op.mapsheet_square = :square")
        .contains("op.mapsheet_quad = :quad AND op.mapsheet_sub_quad = :subQuad")
        .contains("TRIM(op.opening_number) = TRIM(LPAD(:openingNumber, 4))");
    assertThat(q.params().getValue("grid")).isEqualTo("93");
    assertThat(q.params().getValue("letter")).isEqualTo("A");
    assertThat(q.params().getValue("quad")).isEqualTo("1");
    assertThat(q.params().getValue("subQuad")).isEqualTo("2");
  }

  @Test
  void tenureCriteriaJoinCboaWithPrefixAndExactMatches() {
    C c = new C();
    c.licence = "A1";
    c.licenseeOpeningId = "ab";
    c.cp = "01";
    c.timberMark = "TM1";
    c.block = "B1";
    StandardsUnitSearchDao.Query q = c.query();
    assertThat(q.sql()).contains("the.cut_block_open_admin cboa").contains("cboa.opening_id = op.opening_id")
        .contains("cboa.forest_file_id LIKE :forestFileId")
        .contains("op.licensee_opening_id LIKE :licenseeOpeningId")
        .contains("cboa.cutting_permit_id = :cp").contains("cboa.timber_mark = :timberMark")
        .contains("cboa.cut_block_id = :block")
        // a ministry user with no client: no client tables
        .doesNotContain("forest_file_client");
    assertThat(q.params().getValue("forestFileId")).isEqualTo("A1%");
    // not upper-cased, prefix only
    assertThat(q.params().getValue("licenseeOpeningId")).isEqualTo("ab%");
  }

  @Test
  void becCriteriaAreExactOnStockingEcology() {
    C c = new C();
    c.p1 = "93A";
    c.bec = new BecFields("IDF", "dk", "1", "a", "01", "b", "s1");
    String sql = c.query().sql();
    assertThat(sql).contains("the.stocking_ecology se").contains("su.stocking_standard_unit_id = se.stocking_standard_unit_id")
        .contains("se.bgc_zone_code = :bgcZone").contains("se.bgc_subzone_code = :bgcSubzone")
        .contains("se.bgc_variant = :bgcVariant").contains("se.bgc_phase = :bgcPhase")
        .contains("se.bec_site_series = :siteSeries").contains("se.bec_site_type = :siteType")
        .contains("se.bec_seral = :seral");
  }

  @Test
  void standardsIdIgnoresEveryOtherCriterion() {
    C c = new C();
    c.standardsId = 77L;
    c.p1 = "93A";
    c.orgUnitNo = 1817L;
    c.client = "00012345";
    c.category = "FTML";
    c.viewable = true;
    c.bec = new BecFields("IDF", "", "", "", "", "", "");
    c.dateType = "RD";
    StandardsUnitSearchDao.Query q = c.query();
    assertThat(q.sql()).contains("su.standards_regime_id = :standardsId")
        .doesNotContain(":grid").doesNotContain(":orgUnitNo").doesNotContain(":category")
        .doesNotContain("stocking_ecology").doesNotContain("stocking_milestone sm")
        .doesNotContain("open_viewable_category")
        // ministry user (no user client): the client is ignored too, though cboa is joined
        .contains("the.cut_block_open_admin cboa").doesNotContain("forest_file_client")
        .doesNotContain("COALESCE(cbcr.client_number");
  }

  @Test
  void standardsIdStillRestrictsAUserWithAClient() {
    C c = new C();
    c.standardsId = 77L;
    c.client = "00012345";
    c.userClient = "00012345";
    c.locn = "00";
    String sql = c.query().sql();
    assertThat(sql).contains("forest_file_client ffca")
        .contains("COALESCE(cbcr.client_number, cbco.client_number, ffca.client_number) = :client")
        .contains("COALESCE(cbcr.client_locn_code, cbco.client_locn_code, ffca.client_locn_code) = :locn");
  }

  @Test
  void viewableUnionIgnoresCategoryAndClient() {
    C c = new C();
    c.p1 = "93A";
    c.client = "00012345";
    c.category = "FTML";
    c.viewable = true;
    String sql = c.query().sql();
    int union = sql.indexOf(" UNION ");
    String main = sql.substring(0, union);
    String other = sql.substring(union);
    assertThat(main).contains("op.open_category_code = :category").contains("COALESCE(cbcr.client_number")
        .doesNotContain("open_viewable_category");
    assertThat(other).contains("open_viewable_category").contains("op.mapsheet_grid = LPAD(:grid, 3)")
        .doesNotContain(":category").doesNotContain("COALESCE(cbcr.client_number");
  }

  @Test
  void dateTypesFilterTheirOwnDates() {
    C d = new C();
    d.p1 = "93A";
    d.dateType = "D";
    StandardsUnitSearchDao.Query q = d.query();
    assertThat(q.sql()).contains("the.cut_block_open_admin cboa")
        .contains("cboa.disturbance_start_date BETWEEN :from AND :to");
    assertThat(q.params().getValue("from")).isEqualTo(Date.valueOf("2024-01-01"));

    C rd = new C();
    rd.p1 = "93A";
    rd.dateType = "RD";
    assertThat(rd.query().sql()).contains("the.stocking_milestone sm")
        .contains("su.stocking_standard_unit_id = sm.stocking_standard_unit_id(+)")
        .contains("sm.silv_milestone_type_code = 'RG' AND sm.due_late_date BETWEEN :from AND :to")
        .doesNotContain("cut_block_open_admin cboa");

    C fg = new C();
    fg.p1 = "93A";
    fg.dateType = "FG";
    assertThat(fg.query().sql()).contains("sm.silv_milestone_type_code = 'FG'")
        .contains("((sm.due_early_date BETWEEN :from AND :to) OR (sm.due_late_date BETWEEN :from AND :to))");
  }

  @Test
  void dateTypeWithoutDatesComparesWithNull() {
    C c = new C();
    c.p1 = "93A";
    c.dateType = "D";
    c.from = null;
    c.to = null;
    StandardsUnitSearchDao.Query q = c.query();
    assertThat(q.sql()).contains("BETWEEN :from AND :to");
    assertThat(q.params().getValue("from")).isNull();
  }

  @Test
  void sortByOpeningOrLicence() {
    assertThat(StandardsUnitSearchDao.orderBy("O")).startsWith("opening_disp,");
    assertThat(StandardsUnitSearchDao.orderBy("L")).startsWith("forest_file_id,");
  }
}
