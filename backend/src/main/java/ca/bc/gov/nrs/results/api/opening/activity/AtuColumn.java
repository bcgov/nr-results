package ca.bc.gov.nrs.results.api.opening.activity;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The {@code ACTIVITY_TREATMENT_UNIT} columns that {@code RESULTS_ATU.change} writes with
 * {@code col = DECODE(gb_col, 'Y', g_col, col)}, in the order of that UPDATE (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00850__RESULTS_ATU.sql} 2676-2729). The key, {@code ACTIVITY_TU_SEQ_NO} and the
 * audit columns are not in this list (never updated by change).
 *
 * <p>Java types: key/foreign-key numbers {@link Long}; every other NUMBER {@link BigDecimal} (Oracle rounds to
 * the column's scale on write, as it did for the legacy VARCHAR2-to-NUMBER parameters); DATE {@link LocalDate};
 * VARCHAR2 {@link String}.
 *
 * <p>{@link #routed} columns are the actual / planned pairs that legacy kept private: callers set them through
 * {@link AtuPa} ({@code set_pa_*}), never directly ({@link AtuDraft#set} refuses them).
 */
public enum AtuColumn {
  ORG_UNIT_NO(Long.class, false),
  OPENING_ID(Long.class, false),
  SILVICULTURE_PROJECT_ID(Long.class, false),
  PROJECT_UNIT_ID(Long.class, false),
  SILV_BASE_CODE(String.class, false),
  SILV_TECHNIQUE_CODE(String.class, true),
  SILV_METHOD_CODE(String.class, true),
  SILV_OBJECTIVE_CODE_1(String.class, true),
  SILV_OBJECTIVE_CODE_2(String.class, true),
  SILV_OBJECTIVE_CODE_3(String.class, true),
  SILV_FUND_SRCE_CODE(String.class, true),
  SILV_ACTIVITY_MEASUREMENT_CODE(String.class, false),
  ACTIVITY_LICENSEE_ID(String.class, false),
  TREATMENT_AMOUNT(BigDecimal.class, true),
  ACTUAL_TREATMENT_COST(BigDecimal.class, true),
  ACT_PLANTED_NO(BigDecimal.class, false),
  PLAN_SILV_TECHNIQUE_CODE(String.class, true),
  PLAN_SILV_METHOD_CODE(String.class, true),
  PLAN_SILV_FUND_SRCE_CODE(String.class, true),
  PLANNED_DATE(LocalDate.class, true),
  PLANNED_TREATMENT_AMOUNT(BigDecimal.class, true),
  PLANNED_TREATMENT_COST(BigDecimal.class, true),
  PLAN_SILV_OBJECTIVE_CODE_1(String.class, true),
  PLAN_SILV_OBJECTIVE_CODE_2(String.class, true),
  PLAN_SILV_OBJECTIVE_CODE_3(String.class, true),
  TARGET_PREPARED_SPOTS(BigDecimal.class, false),
  PRUNING_MIN_CROWN_PCT(BigDecimal.class, false),
  PRUNE_HEIGHT(BigDecimal.class, false),
  STEMS_TO_PRUNE(BigDecimal.class, false),
  TOTAL_STEMS_PER_HA(BigDecimal.class, false),
  MIN_ACCEPTABLE_DENSITY(BigDecimal.class, false),
  INTER_TREE_MIN_DISTANCE(BigDecimal.class, false),
  INTER_TREE_TARGET_DISTANCE(BigDecimal.class, false),
  INTER_TREE_VARIATION(BigDecimal.class, false),
  MAX_TREES_PER_PLOT(BigDecimal.class, false),
  MAX_TREES_PER_HA(BigDecimal.class, false),
  SURVEY_PLANNED_NUM_PLOTS(BigDecimal.class, true),
  SURVEY_ACTUAL_NUM_PLOTS(BigDecimal.class, true),
  SURVEY_MIN_PLOTS_PER_STRATUM(BigDecimal.class, false),
  SILV_TREE_SPECIES_CODE(String.class, false),
  ATU_START_DATE(LocalDate.class, false),
  ATU_COMPLETION_DATE(LocalDate.class, true),
  RESULTS_IND(String.class, false),
  UNIT_BID_PRICE(BigDecimal.class, false),
  FIA_PROJECT_ID(String.class, false),
  RESULTS_SUBMISSION_ID(Long.class, false),
  DISTURBANCE_CODE(String.class, false),
  SILV_SYSTEM_CODE(String.class, false),
  SILV_SYSTEM_VARIANT_CODE(String.class, false),
  SILV_CUT_PHASE_CODE(String.class, false),
  CUT_BLOCK_OPEN_ADMIN_ID(Long.class, false),
  DISTURBANCE_COMPLETED_IND(String.class, false);

  private final Class<?> type;
  private final boolean routed;

  AtuColumn(Class<?> type, boolean routed) {
    this.type = type;
    this.routed = routed;
  }

  /** The Java type of the column's value. */
  public Class<?> type() {
    return type;
  }

  /** An actual/planned column with a private legacy setter (written only through {@link AtuPa}). */
  public boolean routed() {
    return routed;
  }

  /** The lower-case column name for SQL. */
  public String sqlName() {
    return name().toLowerCase(java.util.Locale.ROOT);
  }
}
