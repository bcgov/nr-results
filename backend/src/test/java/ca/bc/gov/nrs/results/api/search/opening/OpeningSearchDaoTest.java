package ca.bc.gov.nrs.results.api.search.opening;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The SQL reproduces RESULTS_56_OPEN_TEN_SRCH_V002.GET's clauses, including its quirks. */
class OpeningSearchDaoTest {

  private static OpeningSearchDao.Criteria crit(Long openingId, String client, String userClient, String category,
      boolean viewable, String dateType) {
    return new OpeningSearchDao.Criteria(null, client, "", userClient, " 82A", "", "", "", "", openingId, "", "", "",
        "", "", category, "", dateType, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31), viewable, "O");
  }

  @Test
  void plainSearchUsesPrimeLicenceAndOpeningParts() {
    String sql = OpeningSearchDao.build(crit(null, "", null, "", false, "")).sql();
    assertThat(sql).contains("prime.opening_prime_licence_ind = 'Y'")
        .contains("op.mapsheet_grid = :grid").contains("op.mapsheet_letter = :letter")
        .doesNotContain("cut_block_open_admin cboa").doesNotContain("UNION");
  }

  @Test
  void viewableUnionIgnoresCategoryAndClient() {
    String sql = OpeningSearchDao.build(crit(null, "00012345", null, "FTML", true, "")).sql();
    int union = sql.indexOf(" UNION ");
    String main = sql.substring(0, union);
    String other = sql.substring(union);
    assertThat(main).contains("op.open_category_code = :category").contains("COALESCE(cbcr.client_number");
    assertThat(other).contains("open_viewable_category").doesNotContain(":category").doesNotContain("COALESCE(cbcr.client_number");
  }

  @Test
  void openingIdIgnoresOtherCriteriaButAddsDeletedStub() {
    String sql = OpeningSearchDao.build(crit(42L, "00012345", null, "FTML", true, "")).sql();
    assertThat(sql).contains("op.opening_id = :openingId").doesNotContain(":grid").doesNotContain(":category")
        .contains("results_audit_action_code = 'DEL'").doesNotContain("open_viewable_category")
        // no user client and an opening id: the client WHERE is not applied
        .doesNotContain("COALESCE(cbcr.client_number");
  }

  @Test
  void licenseeOpeningIdSearchIsStillRestrictedToTheirClient() {
    String sql = OpeningSearchDao.build(crit(42L, "00012345", "00012345", "", false, "")).sql();
    assertThat(sql).contains("forest_file_client ffca").contains("COALESCE(cbcr.client_number");
  }

  @Test
  void milestoneDateTypeJoinsMilestonesEvenOnOpeningIdSearch() {
    String sql = OpeningSearchDao.build(crit(42L, "", null, "", false, "Regen Delay")).sql();
    assertThat(sql).contains("the.stocking_milestone sm").doesNotContain("silv_milestone_type_code = 'RG'");
  }

  @Test
  void freeGrowingMatchesEitherDueDate() {
    String sql = OpeningSearchDao.build(crit(null, "", null, "", false, "Free Growing")).sql();
    assertThat(sql).contains("(sm.due_early_date BETWEEN :from AND :to) OR (sm.due_late_date BETWEEN :from AND :to)");
  }
}
