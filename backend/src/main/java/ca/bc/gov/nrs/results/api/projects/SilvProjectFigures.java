package ca.bc.gov.nrs.results.api.projects;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * The derived project figures of RESULTS525 ({@code RESULTS_SILVICULTURE_PROJECT.get_*}, nr-mof-db
 * {@code PACKAGE_BODIES/V9.00878} 1122-1440; docs/legacy/plsql-catalog.md "Derived figures") and the labels
 * {@code MaintainProjectsFieldManager} chose for them. The SQL aggregates come from {@link Proj525Dao#figures}; the
 * branching each function did after its SELECT is here.
 */
public final class SilvProjectFigures {

  public static final String AVG_UNIT_COST_LABEL = "Avg Unit Cost";
  public static final String AVG_UNIT_BID_PRICE_LABEL = "Avg Unit Bid Price";
  public static final String TOTAL_PLANNED_LABEL = "Total Planned On-Site Cost";
  public static final String TOTAL_ACTUAL_LABEL = "Total Actual On-Site Cost";

  private SilvProjectFigures() {}

  /**
   * The aggregates the functions selected.
   *
   * @param actualCost        SUM(actual_treatment_cost)
   * @param plannedCost       SUM(planned_treatment_cost)
   * @param completedUnits    COUNT(atu_completion_date)
   * @param completedArea     get_completed_area
   * @param remainingArea     get_remaining_area
   * @param completedPlots    get_completed_plots
   * @param remainingPlots    get_remaining_plots
   * @param completedTrees    get_completed_trees
   * @param plannedTrees      planted, planned planting stock (get_remaining_trees 'N')
   * @param actualTrees       planted, actual planting stock (get_remaining_trees 'Y')
   * @param avgBidPrice       get_avg_unit_bid_price's AVG
   * @param bidPriceSum       get_avg_unit_bid_price's SUM(unit_bid_price)
   * @param costSum           get_avg_unit_cost's planned cost
   * @param amountSum         get_avg_unit_cost's treated amount (trees / plots / planned amount)
   * @param costBidPriceSum   get_avg_unit_cost's SUM(unit_bid_price)
   */
  public record Aggregates(
      BigDecimal actualCost,
      BigDecimal plannedCost,
      long completedUnits,
      BigDecimal completedArea,
      BigDecimal remainingArea,
      BigDecimal completedPlots,
      BigDecimal remainingPlots,
      BigDecimal completedTrees,
      BigDecimal plannedTrees,
      BigDecimal actualTrees,
      BigDecimal avgBidPrice,
      BigDecimal bidPriceSum,
      BigDecimal costSum,
      BigDecimal amountSum,
      BigDecimal costBidPriceSum) {}

  /** {@code get_planned_onsite_cost}: 0 once any unit is complete, else SUM(planned_treatment_cost). */
  static BigDecimal plannedOnsiteCost(Aggregates a) {
    return a.completedUnits() > 0 ? BigDecimal.ZERO : a.plannedCost();
  }

  /** {@code get_actual_onsite_cost}: SUM(actual_treatment_cost) once any unit is complete, else 0. */
  static BigDecimal actualOnsiteCost(Aggregates a) {
    return a.completedUnits() > 0 ? a.actualCost() : BigDecimal.ZERO;
  }

  /**
   * {@code get_remaining_trees}: when either planned or actual trees is above 0,
   * {@code GREATEST(NVL(planned,0) - NVL(actual,0), 0)}; else NULL.
   */
  static BigDecimal remainingTrees(BigDecimal planned, BigDecimal actual) {
    boolean any = planned != null && planned.signum() > 0 || actual != null && actual.signum() > 0;
    if (!any) return null;
    BigDecimal d = nvl(planned).subtract(nvl(actual));
    return d.signum() < 0 ? BigDecimal.ZERO : d;
  }

  /** {@code get_avg_unit_bid_price}: NULL unless some unit bid price is set (sum not 0), then ROUND(avg, 2). */
  static BigDecimal avgUnitBidPrice(BigDecimal avg, BigDecimal bidPriceSum) {
    if (nvl(bidPriceSum).signum() == 0 || avg == null) return null;
    return avg.setScale(2, RoundingMode.HALF_UP);
  }

  /**
   * {@code get_avg_unit_cost}: cost / amount, NULL when any unit bid price is set (sum not 0), ROUND(, 2); a NULL
   * operand gives NULL and an error (division by zero) NULL (WHEN OTHERS).
   */
  static BigDecimal avgUnitCost(BigDecimal cost, BigDecimal amount, BigDecimal bidPriceSum) {
    if (nvl(bidPriceSum).signum() != 0) return null;
    if (cost == null || amount == null || amount.signum() == 0) return null;
    return cost.divide(amount, MathContext.DECIMAL128).setScale(2, RoundingMode.HALF_UP);
  }

  /**
   * {@code getAvgUnitCostBidPriceLabel/Value}: the average bid price when there is one (not ""), else the average
   * unit cost.
   */
  static String[] avgLabelAndValue(String avgUnitCost, String avgUnitBidPrice) {
    return avgUnitBidPrice.isEmpty() ? new String[] {AVG_UNIT_COST_LABEL, avgUnitCost}
        : new String[] {AVG_UNIT_BID_PRICE_LABEL, avgUnitBidPrice};
  }

  /**
   * {@code getTotalOnSiteCostLabel/Value}: the actual cost when not "" (it is "0", not "", while nothing is
   * complete, so legacy nearly always showed "Actual"), else the planned cost.
   */
  static String[] onSiteLabelAndValue(String planned, String actual) {
    return actual.isEmpty() ? new String[] {TOTAL_PLANNED_LABEL, planned}
        : new String[] {TOTAL_ACTUAL_LABEL, actual};
  }

  /** Oracle NUMBER text (no trailing zeros), "" for NULL, as the JDBC getString the beans used. */
  static String text(BigDecimal v) {
    if (v == null) return "";
    BigDecimal s = v.stripTrailingZeros();
    return (s.scale() < 0 ? s.setScale(0) : s).toPlainString();
  }

  private static BigDecimal nvl(BigDecimal v) {
    return v == null ? BigDecimal.ZERO : v;
  }
}
