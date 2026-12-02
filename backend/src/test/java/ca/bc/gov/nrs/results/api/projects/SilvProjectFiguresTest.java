package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** The derived figures' branching (RESULTS_SILVICULTURE_PROJECT.get_*) and the 525 labels. */
class SilvProjectFiguresTest {

  private static BigDecimal d(String s) {
    return new BigDecimal(s);
  }

  private static SilvProjectFigures.Aggregates agg(long completed) {
    return new SilvProjectFigures.Aggregates(d("50"), d("80"), completed, null, null, null, null, null, null, null,
        null, null, null, null, null);
  }

  @Test
  void onsiteCostsSwitchOnceAUnitIsComplete() {
    assertThat(SilvProjectFigures.plannedOnsiteCost(agg(0))).isEqualByComparingTo("80");
    assertThat(SilvProjectFigures.actualOnsiteCost(agg(0))).isEqualByComparingTo("0");
    assertThat(SilvProjectFigures.plannedOnsiteCost(agg(1))).isEqualByComparingTo("0");
    assertThat(SilvProjectFigures.actualOnsiteCost(agg(1))).isEqualByComparingTo("50");
  }

  @Test
  void remainingTreesNeverNegativeAndNullWithoutTrees() {
    assertThat(SilvProjectFigures.remainingTrees(d("100"), d("30"))).isEqualByComparingTo("70");
    assertThat(SilvProjectFigures.remainingTrees(d("10"), d("30"))).isEqualByComparingTo("0");
    assertThat(SilvProjectFigures.remainingTrees(null, null)).isNull();
    assertThat(SilvProjectFigures.remainingTrees(BigDecimal.ZERO, null)).isNull();
  }

  @Test
  void averagesDependOnWhetherABidPriceIsSet() {
    assertThat(SilvProjectFigures.avgUnitBidPrice(d("1.235"), d("5"))).isEqualByComparingTo("1.24");
    assertThat(SilvProjectFigures.avgUnitBidPrice(d("1.2"), null)).isNull();
    assertThat(SilvProjectFigures.avgUnitCost(d("100"), d("3"), null)).isEqualByComparingTo("33.33");
    assertThat(SilvProjectFigures.avgUnitCost(d("100"), d("3"), d("1"))).isNull();
    assertThat(SilvProjectFigures.avgUnitCost(d("100"), null, null)).isNull();
    assertThat(SilvProjectFigures.avgUnitCost(d("100"), BigDecimal.ZERO, null)).isNull();
  }

  @Test
  void labelsFollowTheFieldManager() {
    assertThat(SilvProjectFigures.avgLabelAndValue("2.5", "")).containsExactly("Avg Unit Cost", "2.5");
    assertThat(SilvProjectFigures.avgLabelAndValue("2.5", "3")).containsExactly("Avg Unit Bid Price", "3");
    assertThat(SilvProjectFigures.onSiteLabelAndValue("80", "0")).containsExactly("Total Actual On-Site Cost", "0");
    assertThat(SilvProjectFigures.onSiteLabelAndValue("80", "")).containsExactly("Total Planned On-Site Cost", "80");
  }

  @Test
  void numberTextHasNoTrailingZeros() {
    assertThat(SilvProjectFigures.text(d("12.50"))).isEqualTo("12.5");
    assertThat(SilvProjectFigures.text(d("100"))).isEqualTo("100");
    assertThat(SilvProjectFigures.text(null)).isEmpty();
  }
}
