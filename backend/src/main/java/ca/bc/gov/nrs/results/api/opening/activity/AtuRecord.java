package ca.bc.gov.nrs.results.api.opening.activity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.Map;

/**
 * One {@code ACTIVITY_TREATMENT_UNIT} row, every column in table order (nr-mof-db
 * {@code TABLES/V2.00044__ACTIVITY_TREATMENT_UNIT.sql}): the read model of {@code RESULTS_ATU.get}
 * (V9.00850 body 1955-2090), which selected all of them.
 *
 * <p>The planned/actual pairs are both present; {@link #pa(AtuPa)} gives the legacy {@code get_pa_*} value
 * ({@code set_plans_and_actuals}: the actual column when {@link #isActual()}, else the planned one).
 * Dates are the day of the DATE (ATU dates are entered without a time).
 */
public record AtuRecord(
    Long activityTreatmentUnitId,
    Long activityTuSeqNo,
    Long orgUnitNo,
    Long openingId,
    Long silvicultureProjectId,
    Long projectUnitId,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvObjectiveCode1,
    String silvObjectiveCode2,
    String silvObjectiveCode3,
    String silvFundSrceCode,
    String silvActivityMeasurementCode,
    String activityLicenseeId,
    BigDecimal treatmentAmount,
    BigDecimal actualTreatmentCost,
    BigDecimal actPlantedNo,
    String planSilvTechniqueCode,
    String planSilvMethodCode,
    String planSilvFundSrceCode,
    LocalDate plannedDate,
    BigDecimal plannedTreatmentAmount,
    BigDecimal plannedTreatmentCost,
    String planSilvObjectiveCode1,
    String planSilvObjectiveCode2,
    String planSilvObjectiveCode3,
    BigDecimal targetPreparedSpots,
    BigDecimal pruningMinCrownPct,
    BigDecimal pruneHeight,
    BigDecimal stemsToPrune,
    BigDecimal minAcceptableDensity,
    BigDecimal totalStemsPerHa,
    BigDecimal interTreeTargetDistance,
    BigDecimal interTreeVariation,
    BigDecimal interTreeMinDistance,
    BigDecimal maxTreesPerPlot,
    BigDecimal maxTreesPerHa,
    BigDecimal surveyPlannedNumPlots,
    BigDecimal surveyActualNumPlots,
    BigDecimal surveyMinPlotsPerStratum,
    String silvTreeSpeciesCode,
    LocalDate atuStartDate,
    LocalDate atuCompletionDate,
    String resultsInd,
    BigDecimal unitBidPrice,
    String fiaProjectId,
    Long resultsSubmissionId,
    String disturbanceCode,
    String silvSystemCode,
    String silvSystemVariantCode,
    String silvCutPhaseCode,
    Long cutBlockOpenAdminId,
    String disturbanceCompletedInd,
    String entryUserid,
    LocalDateTime entryTimestamp,
    String updateUserid,
    LocalDateTime updateTimestamp,
    Long revisionCount) {

  /** From a {@code SELECT *} row (upper-case column names, Oracle JDBC types). */
  public static AtuRecord fromRow(Map<String, Object> row) {
    return new AtuRecord(
        lng(row, "ACTIVITY_TREATMENT_UNIT_ID"),
        lng(row, "ACTIVITY_TU_SEQ_NO"),
        lng(row, "ORG_UNIT_NO"),
        lng(row, "OPENING_ID"),
        lng(row, "SILVICULTURE_PROJECT_ID"),
        lng(row, "PROJECT_UNIT_ID"),
        str(row, "SILV_BASE_CODE"),
        str(row, "SILV_TECHNIQUE_CODE"),
        str(row, "SILV_METHOD_CODE"),
        str(row, "SILV_OBJECTIVE_CODE_1"),
        str(row, "SILV_OBJECTIVE_CODE_2"),
        str(row, "SILV_OBJECTIVE_CODE_3"),
        str(row, "SILV_FUND_SRCE_CODE"),
        str(row, "SILV_ACTIVITY_MEASUREMENT_CODE"),
        str(row, "ACTIVITY_LICENSEE_ID"),
        dec(row, "TREATMENT_AMOUNT"),
        dec(row, "ACTUAL_TREATMENT_COST"),
        dec(row, "ACT_PLANTED_NO"),
        str(row, "PLAN_SILV_TECHNIQUE_CODE"),
        str(row, "PLAN_SILV_METHOD_CODE"),
        str(row, "PLAN_SILV_FUND_SRCE_CODE"),
        date(row, "PLANNED_DATE"),
        dec(row, "PLANNED_TREATMENT_AMOUNT"),
        dec(row, "PLANNED_TREATMENT_COST"),
        str(row, "PLAN_SILV_OBJECTIVE_CODE_1"),
        str(row, "PLAN_SILV_OBJECTIVE_CODE_2"),
        str(row, "PLAN_SILV_OBJECTIVE_CODE_3"),
        dec(row, "TARGET_PREPARED_SPOTS"),
        dec(row, "PRUNING_MIN_CROWN_PCT"),
        dec(row, "PRUNE_HEIGHT"),
        dec(row, "STEMS_TO_PRUNE"),
        dec(row, "MIN_ACCEPTABLE_DENSITY"),
        dec(row, "TOTAL_STEMS_PER_HA"),
        dec(row, "INTER_TREE_TARGET_DISTANCE"),
        dec(row, "INTER_TREE_VARIATION"),
        dec(row, "INTER_TREE_MIN_DISTANCE"),
        dec(row, "MAX_TREES_PER_PLOT"),
        dec(row, "MAX_TREES_PER_HA"),
        dec(row, "SURVEY_PLANNED_NUM_PLOTS"),
        dec(row, "SURVEY_ACTUAL_NUM_PLOTS"),
        dec(row, "SURVEY_MIN_PLOTS_PER_STRATUM"),
        str(row, "SILV_TREE_SPECIES_CODE"),
        date(row, "ATU_START_DATE"),
        date(row, "ATU_COMPLETION_DATE"),
        str(row, "RESULTS_IND"),
        dec(row, "UNIT_BID_PRICE"),
        str(row, "FIA_PROJECT_ID"),
        lng(row, "RESULTS_SUBMISSION_ID"),
        str(row, "DISTURBANCE_CODE"),
        str(row, "SILV_SYSTEM_CODE"),
        str(row, "SILV_SYSTEM_VARIANT_CODE"),
        str(row, "SILV_CUT_PHASE_CODE"),
        lng(row, "CUT_BLOCK_OPEN_ADMIN_ID"),
        str(row, "DISTURBANCE_COMPLETED_IND"),
        str(row, "ENTRY_USERID"),
        ts(row, "ENTRY_TIMESTAMP"),
        str(row, "UPDATE_USERID"),
        ts(row, "UPDATE_TIMESTAMP"),
        lng(row, "REVISION_COUNT"));
  }

  /** {@code activity_is_actual}: {@code RESULTS_IND = 'Y' OR ATU_COMPLETION_DATE IS NOT NULL}. */
  public boolean isActual() {
    return "Y".equals(resultsInd) || atuCompletionDate != null;
  }

  /** {@code get_pa_*} after {@code get}: the actual column if actual, else the planned one. */
  public Object pa(AtuPa p) {
    return value(p.column(isActual()));
  }

  /** The value of an updatable column. */
  public Object value(AtuColumn c) {
    return switch (c) {
      case ORG_UNIT_NO -> orgUnitNo;
      case OPENING_ID -> openingId;
      case SILVICULTURE_PROJECT_ID -> silvicultureProjectId;
      case PROJECT_UNIT_ID -> projectUnitId;
      case SILV_BASE_CODE -> silvBaseCode;
      case SILV_TECHNIQUE_CODE -> silvTechniqueCode;
      case SILV_METHOD_CODE -> silvMethodCode;
      case SILV_OBJECTIVE_CODE_1 -> silvObjectiveCode1;
      case SILV_OBJECTIVE_CODE_2 -> silvObjectiveCode2;
      case SILV_OBJECTIVE_CODE_3 -> silvObjectiveCode3;
      case SILV_FUND_SRCE_CODE -> silvFundSrceCode;
      case SILV_ACTIVITY_MEASUREMENT_CODE -> silvActivityMeasurementCode;
      case ACTIVITY_LICENSEE_ID -> activityLicenseeId;
      case TREATMENT_AMOUNT -> treatmentAmount;
      case ACTUAL_TREATMENT_COST -> actualTreatmentCost;
      case ACT_PLANTED_NO -> actPlantedNo;
      case PLAN_SILV_TECHNIQUE_CODE -> planSilvTechniqueCode;
      case PLAN_SILV_METHOD_CODE -> planSilvMethodCode;
      case PLAN_SILV_FUND_SRCE_CODE -> planSilvFundSrceCode;
      case PLANNED_DATE -> plannedDate;
      case PLANNED_TREATMENT_AMOUNT -> plannedTreatmentAmount;
      case PLANNED_TREATMENT_COST -> plannedTreatmentCost;
      case PLAN_SILV_OBJECTIVE_CODE_1 -> planSilvObjectiveCode1;
      case PLAN_SILV_OBJECTIVE_CODE_2 -> planSilvObjectiveCode2;
      case PLAN_SILV_OBJECTIVE_CODE_3 -> planSilvObjectiveCode3;
      case TARGET_PREPARED_SPOTS -> targetPreparedSpots;
      case PRUNING_MIN_CROWN_PCT -> pruningMinCrownPct;
      case PRUNE_HEIGHT -> pruneHeight;
      case STEMS_TO_PRUNE -> stemsToPrune;
      case MIN_ACCEPTABLE_DENSITY -> minAcceptableDensity;
      case TOTAL_STEMS_PER_HA -> totalStemsPerHa;
      case INTER_TREE_TARGET_DISTANCE -> interTreeTargetDistance;
      case INTER_TREE_VARIATION -> interTreeVariation;
      case INTER_TREE_MIN_DISTANCE -> interTreeMinDistance;
      case MAX_TREES_PER_PLOT -> maxTreesPerPlot;
      case MAX_TREES_PER_HA -> maxTreesPerHa;
      case SURVEY_PLANNED_NUM_PLOTS -> surveyPlannedNumPlots;
      case SURVEY_ACTUAL_NUM_PLOTS -> surveyActualNumPlots;
      case SURVEY_MIN_PLOTS_PER_STRATUM -> surveyMinPlotsPerStratum;
      case SILV_TREE_SPECIES_CODE -> silvTreeSpeciesCode;
      case ATU_START_DATE -> atuStartDate;
      case ATU_COMPLETION_DATE -> atuCompletionDate;
      case RESULTS_IND -> resultsInd;
      case UNIT_BID_PRICE -> unitBidPrice;
      case FIA_PROJECT_ID -> fiaProjectId;
      case RESULTS_SUBMISSION_ID -> resultsSubmissionId;
      case DISTURBANCE_CODE -> disturbanceCode;
      case SILV_SYSTEM_CODE -> silvSystemCode;
      case SILV_SYSTEM_VARIANT_CODE -> silvSystemVariantCode;
      case SILV_CUT_PHASE_CODE -> silvCutPhaseCode;
      case CUT_BLOCK_OPEN_ADMIN_ID -> cutBlockOpenAdminId;
      case DISTURBANCE_COMPLETED_IND -> disturbanceCompletedInd;
    };
  }

  static Long lng(Map<String, Object> row, String col) {
    Object v = row.get(col);
    return v == null ? null : ((Number) v).longValue();
  }

  static String str(Map<String, Object> row, String col) {
    Object v = row.get(col);
    return v == null ? null : v.toString();
  }

  static BigDecimal dec(Map<String, Object> row, String col) {
    Object v = row.get(col);
    if (v == null) return null;
    return v instanceof BigDecimal b ? b : new BigDecimal(v.toString());
  }

  static LocalDate date(Map<String, Object> row, String col) {
    LocalDateTime t = ts(row, col);
    return t == null ? null : t.toLocalDate();
  }

  static LocalDateTime ts(Map<String, Object> row, String col) {
    Object v = row.get(col);
    if (v == null) return null;
    if (v instanceof LocalDateTime t) return t;
    if (v instanceof LocalDate d) return d.atStartOfDay();
    if (v instanceof java.sql.Timestamp t) return t.toLocalDateTime();
    if (v instanceof java.sql.Date d) return d.toLocalDate().atStartOfDay();
    if (v instanceof Date d) return new java.sql.Timestamp(d.getTime()).toLocalDateTime();
    throw new IllegalArgumentException("Not a date: " + col + "=" + v.getClass());
  }
}
