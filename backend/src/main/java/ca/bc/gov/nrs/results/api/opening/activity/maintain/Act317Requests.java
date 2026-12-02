package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import java.util.List;

/**
 * Request bodies of RESULTS317 Maintain Activity Detail. Every value is the text the legacy form posted
 * ({@code Results317MntActRsltsForm.activityBean.*}, {@code plantingStockBean_<n>.*}); {@code null} = "".
 * Values legacy held only in the session form (silviculture project key, project unit, pruning species, unit bid
 * price, unit of measure, results indicator) are not accepted: the service reads them from the stored activity.
 */
public final class Act317Requests {

  private Act317Requests() {}

  /**
   * Save ({@code handleSave} + {@code RESULTS_317_MNT_ACT_RSLTS.SAVE}).
   *
   * @param newActivityType legacy {@code newActivityType} radio (COMPLETE / PLANNED) of a new activity; ignored for
   *                        an existing one (legacy cleared it on entry)
   * @param revisionCount   ATU revision as loaded (null for a new activity)
   * @param plantingStock   the planting stock grid rows in screen order (PL / DS only; others ignored)
   */
  public record Save(
      TombstoneKeyCheck keyCheck,
      Long revisionCount,
      String newActivityType,
      String licenseeId,
      String silvBaseCode,
      String silvTechniqueCode,
      String silvMethodCode,
      String silvObjectiveCode1,
      String silvObjectiveCode2,
      String silvObjectiveCode3,
      String silvFundSourceCode,
      String plannedDate,
      String plannedTreatmentAmount,
      String plannedTreatmentCost,
      String completionDate,
      String treatmentAmount,
      String actualTreatmentCost,
      String fiaProjectId,
      String projectId,
      String targetPreparedSpots,
      String totalStemsPerHa,
      String stemsToPrune,
      String pruneHeight,
      String pruningMinCrownPct,
      String minAcceptableDensity,
      String interTreeTargetDistance,
      String interTreeMinDistance,
      String interTreeVariation,
      String maxTreesPerPlot,
      String maxTreesPerHa,
      String surveyNumPlots,
      String surveyMinPlotsPerStratum,
      List<StockRow> plantingStock) {}

  /**
   * One planting stock grid row ({@code plantingStockBean_<n>}). {@code seedlotNumber} holds a seedlot or a
   * vegetative lot ({@code V....}), as the single legacy Lot field did.
   */
  public record StockRow(
      String silvTreeSpeciesCode,
      String numberPlanted,
      String plantedNoBeyondXferLimit,
      String climateBasedSeedXferInd,
      String sparRequestId,
      String seedlotNumber,
      String bidPricePerTree) {}

  /** Delete ({@code handleDelete} + {@code RESULTS_317_MNT_ACT_RSLTS.REMOVE}). */
  public record Delete(TombstoneKeyCheck keyCheck, Long revisionCount) {}
}
