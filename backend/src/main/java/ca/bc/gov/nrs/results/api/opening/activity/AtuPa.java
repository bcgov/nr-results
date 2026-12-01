package ca.bc.gov.nrs.results.api.opening.activity;

/**
 * The "planned/actual" (pa) values of {@code RESULTS_ATU}: one value that legacy routes to the actual column when
 * the activity is actual ({@code RESULTS_IND = 'Y'} or {@code ATU_COMPLETION_DATE} not null), otherwise to the
 * planned column ({@code reconcile_planned_vs_actual}, V9.00850 body 1533-1615), and reads back from the matching
 * column ({@code set_plans_and_actuals}, 1617-1654). Declared in the order reconcile applies them.
 */
public enum AtuPa {
  TECHNIQUE_CODE(AtuColumn.SILV_TECHNIQUE_CODE, AtuColumn.PLAN_SILV_TECHNIQUE_CODE),
  METHOD_CODE(AtuColumn.SILV_METHOD_CODE, AtuColumn.PLAN_SILV_METHOD_CODE),
  OBJECTIVE_CODE_1(AtuColumn.SILV_OBJECTIVE_CODE_1, AtuColumn.PLAN_SILV_OBJECTIVE_CODE_1),
  OBJECTIVE_CODE_2(AtuColumn.SILV_OBJECTIVE_CODE_2, AtuColumn.PLAN_SILV_OBJECTIVE_CODE_2),
  OBJECTIVE_CODE_3(AtuColumn.SILV_OBJECTIVE_CODE_3, AtuColumn.PLAN_SILV_OBJECTIVE_CODE_3),
  FUND_SRCE_CODE(AtuColumn.SILV_FUND_SRCE_CODE, AtuColumn.PLAN_SILV_FUND_SRCE_CODE),
  TREATMENT_AMOUNT(AtuColumn.TREATMENT_AMOUNT, AtuColumn.PLANNED_TREATMENT_AMOUNT),
  TREATMENT_COST(AtuColumn.ACTUAL_TREATMENT_COST, AtuColumn.PLANNED_TREATMENT_COST),
  COMPLETION_DATE(AtuColumn.ATU_COMPLETION_DATE, AtuColumn.PLANNED_DATE),
  SURVEY_NUM_PLOTS(AtuColumn.SURVEY_ACTUAL_NUM_PLOTS, AtuColumn.SURVEY_PLANNED_NUM_PLOTS);

  private final AtuColumn actual;
  private final AtuColumn planned;

  AtuPa(AtuColumn actual, AtuColumn planned) {
    this.actual = actual;
    this.planned = planned;
  }

  public AtuColumn actual() {
    return actual;
  }

  public AtuColumn planned() {
    return planned;
  }

  /** The column this value belongs to for an actual / a planned activity. */
  public AtuColumn column(boolean isActual) {
    return isActual ? actual : planned;
  }
}
