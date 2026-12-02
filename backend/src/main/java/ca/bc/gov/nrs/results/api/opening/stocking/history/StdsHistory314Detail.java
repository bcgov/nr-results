package ca.bc.gov.nrs.results.api.opening.stocking.history;

import java.util.List;

/**
 * RESULTS314 Stocking Standard History Details: one archived SU in the selected ("base") event
 * and in the previous ("compare") event of the opening, as
 * {@code RESULTS_314_STCKNG_STD_HIS_DET.GET} returned them (nr-mof-db {@code PACKAGE_BODIES/V9.00809}).
 * A missing side is null (legacy: an empty bean, every field ""). Texts are legacy's
 * ({@code ""} for NULL); the screen applies the {@code CompareSSHistTextTag} display rule.
 *
 * @param suIds   the SU pager: distinct archived STOCKING_STANDARD_UNIT_IDs of both events, ascending
 * @param base    the selected event
 * @param compare the previous event (MAX id below the selected one), or null
 * @param baseUnit    the base SU, or null (not in the base event, or no ecology archive row)
 * @param compareUnit the compare SU, or null
 */
public record StdsHistory314Detail(
    List<String> suIds,
    Event base,
    Event compare,
    Unit baseUnit,
    Unit compareUnit) {

  public StdsHistory314Detail {
    suIds = suIds == null ? List.of() : List.copyOf(suIds);
  }

  /**
   * {@code RESULTS_STCKNG_EVENT_HIST_OBJ} as {@code StockingEventStructWrapper} read it.
   *
   * @param approvedByUserId the object's {@code entry_userid} (OAH.app_ent_by_userid)
   * @param approvedDate     the object's {@code entry_timestamp} (OAH.approve_date, YYYY-MM-DD)
   */
  public record Event(
      String stockingEventHistoryId,
      String actionCode,
      String amendmentNumber,
      String suCount,
      String totalNar,
      String submittedByUserId,
      String esfSubmissionId,
      String amendmentEventTimestamp,
      String approvedByUserId,
      String approvedDate,
      String actionDescription) {}

  /**
   * {@code RESULTS_STCKNG_HIS_DETAILS_OBJ} as {@code StandardsUnitStructWrapper} read it.
   *
   * @param suId            STANDARDS_UNIT_ID (the "SU:" label)
   * @param singleLayerInd  {@code StandardsUnitBean.setLayer}: "Y" / "N" by the code of the last
   *                        layer (by layer id) set, "" with no layers
   * @param layers          at most one per code (I, 1, 2, 3, 4; a later layer of a code replaces an
   *                        earlier one), from the first five archived layers by layer id
   */
  public record Unit(
      String stockingEventHistoryId,
      String stockingStandardUnitId,
      String suId,
      String standardsRegimeId,
      String netArea,
      String maxSoilDisturbance,
      String varianceInd,
      String regenDelayOffsetYears,
      String regenObligationInd,
      String noRegenEarlyOffsetYears,
      String noRegenLateOffsetYears,
      String freeGrowingEarlyOffsetYears,
      String freeGrowingLateOffsetYears,
      String amendmentRationaleComment,
      String standardsRegimeName,
      String expiryDate,
      String standardsObjective,
      String geographicDescription,
      String bgcZoneCode,
      String bgcSubzoneCode,
      String bgcVariant,
      String bgcPhase,
      String becSiteSeriesCd,
      String becSiteSeriesPhaseCd,
      String becSeral,
      String singleLayerInd,
      List<Layer> layers) {

    public Unit {
      layers = layers == null ? List.of() : List.copyOf(layers);
    }
  }

  /** {@code RESULTS_STCKNG_LYR_ARC_OBJ}; species ordered preferred first, then by code. */
  public record Layer(
      String layerId,
      String layerCode,
      String targetStocking,
      String minHorizontal,
      String minPreferred,
      String minPostSpacing,
      String maxPostSpacing,
      String maxConiferous,
      String relativeHeight,
      String treeSizeUnitCode,
      String residualBasalArea,
      String minStockingStandard,
      List<Species> species) {

    public Layer {
      species = species == null ? List.of() : List.copyOf(species);
    }
  }

  /** {@code RESULTS_STKNG_LYR_SPCS_ARC_OBJ}. */
  public record Species(String speciesCode, String speciesDesc, String minHeight, String preferredInd) {}
}
