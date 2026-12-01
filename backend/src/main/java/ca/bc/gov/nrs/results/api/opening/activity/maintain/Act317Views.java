package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/** Responses of RESULTS317 Maintain Activity Detail ({@code RESULTS_317_MNT_ACT_RSLTS.GET}). */
public final class Act317Views {

  private Act317Views() {}

  /**
   * The screen: the activity ({@code null} fields are "" as legacy beans held them) and the button / field
   * flags of {@code Results317ButtonManager} / {@code Results317FieldManager} that depend on the user.
   *
   * @param userPermission    {@code Results317ButtonManager.getUserPermission}: System Admin, or district jurisdiction
   *                          over the opening's org unit, or a client number (Save / Delete / Remove also need it)
   * @param projectIdEnabled  {@code Results317FieldManager.getProjectIdEnabled}: RESULTS_PROJECT_UPDATE or System Admin
   * @param stockBlocksDelete {@code getEnableDelete}: a saved activity that already has planting stock rows
   */
  public record Screen(
      long openingId,
      Activity activity,
      boolean userPermission,
      boolean projectIdEnabled,
      boolean stockBlocksDelete,
      List<UiMessage> messages) {}

  /** Delete done: legacy returned to RESULTS315 with "Delete successful.". */
  public record Deleted(long openingId, long activityTreatmentUnitId, List<UiMessage> messages) {}

  /** {@code ActivityBean} as GET filled it. */
  public record Activity(
      Long activityTreatmentUnitId,
      String licenseeId,
      String projectId,
      String silvBaseCode,
      String silvTechniqueCode,
      String silvMethodCode,
      String silvObjectiveCode1,
      String silvObjectiveCode2,
      String silvObjectiveCode3,
      String silvFundSourceCode,
      String completionDate,
      String plannedDate,
      String resultsInd,
      String actualTreatmentCost,
      String plannedTreatmentCost,
      String treatmentAmount,
      String plannedTreatmentAmount,
      String silvActivityMeasurementCode,
      String fiaProjectId,
      String actPlantedNum,
      String commentsInd,
      String spatialInd,
      String targetPreparedSpots,
      String pruningMinCrownPct,
      String stemsToPrune,
      String totalStemsPerHa,
      String pruneHeight,
      String minAcceptableDensity,
      String interTreeMinDistance,
      String interTreeTargetDistance,
      String interTreeVariation,
      String maxTreesPerPlot,
      String maxTreesPerHa,
      String surveyNumPlots,
      String surveyMinPlotsPerStratum,
      Long revisionCount,
      List<StockRow> plantingStock) {}

  /** One planting stock row ({@code RESULTS_PLANTING_STOCK_OBJ}); Lot = seedlot, else the vegetative lot. */
  public record StockRow(
      int plantRsltSeqNo,
      String silvTreeSpeciesCode,
      String silvTreeSpeciesDesc,
      String numberPlanted,
      String plantedNoBeyondXferLimit,
      String climateBasedSeedXferInd,
      String bidPricePerTree,
      String seedlotNumber,
      String sparRequestId,
      String seedlingStockTypeCode,
      String seedlingContainerCode,
      String seedlingStockAgeCode) {}
}
