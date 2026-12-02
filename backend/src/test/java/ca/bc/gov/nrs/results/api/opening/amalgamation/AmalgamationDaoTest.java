package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Timestamp;
import org.junit.jupiter.api.Test;

/** RESULTS_210_AMALG_APP.GET_MILESTONE_INFORMATION. */
class AmalgamationDaoTest {

  private static final Timestamp DECLARED = Timestamp.valueOf("2020-05-06 00:00:00");
  private static final Timestamp DUE = Timestamp.valueOf("2031-07-01 00:00:00");

  @Test
  void allDeclaredGivesTheLatestDeclaredDate() {
    assertThat(AmalgamationDao.milestoneText("PH", 2, 2, DECLARED, DUE, 5)).isEqualTo("2020-05-06");
    assertThat(AmalgamationDao.milestoneText("FG", 1, 1, DECLARED, DUE, 5)).isEqualTo("2020-05-06");
  }

  @Test
  void postHarvestNotAllDeclaredIsBlank() {
    assertThat(AmalgamationDao.milestoneText("PH", 1, 2, DECLARED, DUE, 5)).isNull();
  }

  @Test
  void regenAndFreeGrowingFallBackToTheDueMonthThenTheLateOffset() {
    assertThat(AmalgamationDao.milestoneText("RG", 0, 2, null, DUE, 5)).isEqualTo("2031-07");
    assertThat(AmalgamationDao.milestoneText("FG", 0, 2, null, null, new BigDecimal("12"))).isEqualTo("12");
    assertThat(AmalgamationDao.milestoneText("FG", 0, 2, null, null, null)).isNull();
  }
}
