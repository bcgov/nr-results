package ca.bc.gov.nrs.results.api.opening.activity.list;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** RESULTS_315_ACTIVITIES.get cursor details (V9.00810 22-98). */
class Act315DaoTest {

  @Test
  void projectIdIsBaseYearOrgSequenceOrBlankWhenAnyPartIsMissing() {
    assertThat(Act315Dao.projectId("PL", new BigDecimal("2006"), "DCR", "0005")).isEqualTo("PL2006DCR0005");
    assertThat(Act315Dao.projectId("PL", null, "DCR", "0005")).isEmpty();
  }

  @Test
  void numbersShowAsTheLegacyAdaptorReadThem() {
    assertThat(Act315Dao.number(new BigDecimal("12.50"))).isEqualTo("12.5");
    assertThat(Act315Dao.number(new BigDecimal("100"))).isEqualTo("100");
    assertThat(Act315Dao.number(null)).isEmpty();
  }

  @Test
  void bothMaxDisturbanceDatesComeFromTheStartDateAsLegacy() {
    assertThat(Act315Dao.MAX_DISTURBANCE).doesNotContain("atu_completion_date")
        .contains("silv_base_code = 'DN'");
  }

  @Test
  void dnRowsShowDisturbanceCodeAndSystemAsTechniqueAndMethod() {
    assertThat(Act315Dao.ROWS)
        .contains("WHEN atu.silv_base_code = 'DN' THEN atu.disturbance_code")
        .contains("WHEN atu.silv_base_code = 'DN' THEN atu.silv_system_code")
        .doesNotContain("ORDER BY");
  }
}
