package ca.bc.gov.nrs.results.api.opening.stocking.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS_MILESTONES.DERIVE_STOCKING_STANDARD_INFO / CALCULATE_OBLIGATION_IND. */
class ApprovedSuReaderTest {

  private static ApprovedSuReader.MilestoneRow m(String type, String late, String early, LocalDateTime declared) {
    return new ApprovedSuReader.MilestoneRow(type, late == null ? null : new BigDecimal(late),
        early == null ? null : new BigDecimal(early), declared);
  }

  @Test
  void deriveTakesEachTypesOffsetsAndDeclaredDate() {
    LocalDateTime d = LocalDateTime.of(2020, 1, 2, 0, 0);
    ApprovedSu.Obligations o = ApprovedSuReader.derive(List.of(m("RG", "4", null, d), m("FG", "20", "12", null),
        m("PH", "1", "1", null)));
    assertThat(o.regenObligationInd()).isEqualTo("Y");
    assertThat(o.regenDelayOffsetYrs()).isEqualByComparingTo("4");
    assertThat(o.regenDeclaredDate()).isEqualTo(d);
    assertThat(o.fgEarlyOffsetYrs()).isEqualByComparingTo("12");
    assertThat(o.fgLateOffsetYrs()).isEqualByComparingTo("20");
    assertThat(o.noRegenEarlyOffsetYrs()).isNull();
  }

  @Test
  void calculateObligationIndIsNWhenAnNrMilestoneExists() {
    ApprovedSu.Obligations o = ApprovedSuReader.derive(List.of(m("NR", "5", "2", null)));
    assertThat(o.regenObligationInd()).isEqualTo("N");
    assertThat(o.noRegenEarlyOffsetYrs()).isEqualByComparingTo("2");
    assertThat(o.noRegenLateOffsetYrs()).isEqualByComparingTo("5");
  }

  @Test
  void deriveLastRowOfATypeWins() {
    ApprovedSu.Obligations o = ApprovedSuReader.derive(List.of(m("FG", "20", "12", null), m("FG", "15", "10", null)));
    assertThat(o.fgLateOffsetYrs()).isEqualByComparingTo("15");
  }

  @Test
  void deriveWithoutMilestonesIsYAndNulls() {
    ApprovedSu.Obligations o = ApprovedSuReader.derive(List.of());
    assertThat(o.regenObligationInd()).isEqualTo("Y");
    assertThat(o.regenDelayOffsetYrs()).isNull();
    assertThat(o.fgLateOffsetYrs()).isNull();
  }
}
