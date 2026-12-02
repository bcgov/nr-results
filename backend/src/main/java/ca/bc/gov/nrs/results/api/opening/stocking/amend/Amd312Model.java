package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.util.List;
import java.util.Map;

/**
 * Request and response shapes of RESULTS312 Stocking Standard Amendment
 * Request (legacy {@code Results312SsAmendRqstForm} beans). Text values are
 * strings as legacy beans held them ({@code ""} for NULL; numbers as Oracle
 * would print them, e.g. {@code "12.5"}), so the screen can compare them with
 * the approved values exactly as legacy {@code compareText} did.
 */
public final class Amd312Model {

  private Amd312Model() {}

  /**
   * The screen (legacy {@code handleGet}): every amended SU of the opening
   * (the pager), the shown SU's layer and species, and the approved values
   * they are compared with.
   *
   * @param suIndex           index in {@code sus} of the shown SU, -1 when there is none
   * @param declared          live milestone declarations of the shown SU (legacy dataBean, drives the field manager)
   * @param layerCode         the shown layer tab: I, 4, 3, 2 or 1
   * @param layer             the shown STOCKING_LAYER_AMD row, null when the SU has no such layer
   * @param approved          legacy compare beans (RESULTS_311_APP_VAR GET_COMPARE + 311 layer/species GETs)
   */
  public record Screen(
      long openingId,
      String openingStatusCode,
      long openingRevisionCount,
      Integer amendmentNumber,
      String approveDate,
      String openCategoryCode,
      String spatialRequiredInd,
      String submittedByUserid,
      String submittedDate,
      List<Su> sus,
      int suIndex,
      Declared declared,
      String layerCode,
      Layer layer,
      List<Species> preferred,
      List<Species> acceptable,
      Approved approved,
      List<FspLink> fspLinks) {}

  /**
   * One STOCKING_STANDARD_UNIT_AMD row (legacy GET cursor row).
   *
   * @param layerIds      the SU's amended layer ids by code: 1..4, and I only when the SU is single-layer
   *                      (legacy {@code layer_single_id}: an I layer and no 1..4 layer)
   * @param stdsRegimeIdDisplayOnly RESULTS_MILESTONES_DECLARED of the SU ('Y'/'N')
   */
  public record Su(
      long stockingStandardUnitId,
      String standardsUnitId,
      String netArea,
      String maxAllowSoilDistPct,
      String standardsRegimeId,
      String standardsRegimeName,
      String expiryDate,
      String standardsObjective,
      String geographicDescription,
      String additionalStandards,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      String amendmentRationaleComment,
      String varianceInd,
      String commentYn,
      String stdsRegimeIdDisplayOnly,
      String regenDate,
      BecFields bec,
      Long stockingEcologyId,
      Long revisionCountSsua,
      Long revisionCountSe,
      Long revisionCountSsu,
      Map<String, Long> layerIds) {}

  /** Live STOCKING_MILESTONE declared dates (yyyy-MM-dd or ""). */
  public record Declared(String regenDeclaredDate, String freeGrowDeclaredDate, String noRegenDeclaredDate) {

    public static final Declared NONE = new Declared("", "", "");
  }

  /** One STOCKING_LAYER_AMD row (legacy Results312SubLayersAmdBean). */
  public record Layer(
      long stockingLayerId,
      String stockingLayerCode,
      String targetStocking,
      String minHorizontalDistance,
      String minPrefStockingStandard,
      String minStockingStandard,
      String residualBasalArea,
      String minPostSpacing,
      String maxPostSpacing,
      String maxConifer,
      String hghtRelativeToComp,
      String treeSizeUnitCode,
      long revisionCount) {}

  /** One STOCKING_LAYER_SPECIES_AMD row: description is {@code CODE - UPPER(description)}. */
  public record Species(String silvTreeSpeciesCode, String speciesDescription, String minHeight, long revisionCount) {}

  /**
   * The approved (live) values the amendment is compared with. {@code found}
   * is false for an SU that only exists in the amendment: legacy compared with
   * blanks then, so every entered value shows as changed.
   */
  public record Approved(
      boolean found,
      String standardsUnitId,
      String netArea,
      String maxAllowSoilDistPct,
      String standardsRegimeId,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      BecFields bec,
      ApprovedLayer layer,
      List<ApprovedSpecies> preferred,
      List<ApprovedSpecies> acceptable) {}

  /** Live STOCKING_LAYER values of the same SU and layer code ("" when there is none). */
  public record ApprovedLayer(
      String targetStocking,
      String minHorizontalDistance,
      String minPrefStockingStandard,
      String minStockingStandard,
      String residualBasalArea,
      String minPostSpacing,
      String maxPostSpacing,
      String maxConifer,
      String hghtRelativeToComp,
      String treeSizeUnitCode) {

    public static final ApprovedLayer EMPTY = new ApprovedLayer("", "", "", "", "", "", "", "", "", "");
  }

  public record ApprovedSpecies(String silvTreeSpeciesCode, String minHeight) {}

  /** RESULTS_GET_FSP_ID_LIST + RESULTS_FSP_AMD_NUM for the FSP ID links. */
  public record FspLink(String fspId, String amendmentNumber) {}

  /** Regime values copied into the SU when a Standards ID is picked (legacy processStandardResults). */
  public record RegimeDefaults(
      String standardsRegimeId,
      String standardsRegimeName,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      String additionalStandards) {}

  /**
   * Outcome of a write; the screen re-reads (legacy re-GET). {@code exhibitARequested}: the save copied the
   * Exhibit A spatial (the screen adds {@code results.web.warning.save.success.exhibit.waiting}).
   */
  public record WriteResult(Long stockingStandardUnitId, boolean regimeChanged, boolean exhibitARequested) {

    public WriteResult(Long stockingStandardUnitId, boolean regimeChanged) {
      this(stockingStandardUnitId, regimeChanged, false);
    }
  }

  // ── requests ─────────────────────────────────────────────────────────

  /**
   * SU "Save" ({@code Save_Su}): no stockingStandardUnitId adds an SU (legacy Add_Su then Save).
   * {@code includeExhibitAInd} "Y": "Include Exhibit A Spatial" checked ({@code p_include_exhibit_a_ind}).
   */
  public record SuSaveRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      Long revisionCountSsua,
      Long stockingEcologyId,
      Long revisionCountSe,
      Long openingRevisionCount,
      String standardsUnitId,
      String netArea,
      String maxAllowSoilDistPct,
      String standardsRegimeId,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      BecFields bec,
      String includeExhibitAInd) {

    /** Without "Include Exhibit A Spatial". */
    public SuSaveRequest(TombstoneKeyCheck keyCheck, Long stockingStandardUnitId, Long revisionCountSsua,
        Long stockingEcologyId, Long revisionCountSe, Long openingRevisionCount, String standardsUnitId,
        String netArea, String maxAllowSoilDistPct, String standardsRegimeId, String regenObligationInd,
        String regenDelayOffsetYrs, String freeGrowEarlyOffsetYrs, String freeGrowLateOffsetYrs,
        String noRegenEarlyOffsetYrs, String noRegenLateOffsetYrs, BecFields bec) {
      this(keyCheck, stockingStandardUnitId, revisionCountSsua, stockingEcologyId, revisionCountSe,
          openingRevisionCount, standardsUnitId, netArea, maxAllowSoilDistPct, standardsRegimeId, regenObligationInd,
          regenDelayOffsetYrs, freeGrowEarlyOffsetYrs, freeGrowLateOffsetYrs, noRegenEarlyOffsetYrs,
          noRegenLateOffsetYrs, bec, null);
    }
  }

  /** Rationale "Save" (legacy {@code Save} = MAINLINE('SAVE')): the rationale, everything else as loaded. */
  public record RationaleSaveRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      Long revisionCountSsua,
      Long openingRevisionCount,
      String amendmentRationaleComment) {}

  /** SU "Delete" ({@code Delete_Su}). */
  public record SuDeleteRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      Long revisionCountSsua,
      Long revisionCountSe,
      Long openingRevisionCount) {}

  /** Layer "Save" ({@code Save Layer}). No revisionCount inserts the layer (legacy add path). */
  public record LayerSaveRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      String stockingLayerCode,
      Long stockingLayerId,
      Long revisionCount,
      Long openingRevisionCount,
      String targetStocking,
      String minHorizontalDistance,
      String minPrefStockingStandard,
      String minStockingStandard,
      String residualBasalArea,
      String minPostSpacing,
      String maxPostSpacing,
      String maxConifer,
      String hghtRelativeToComp,
      String treeSizeUnitCode) {}

  /** Layer "Delete" / "Convert To Multi|Single Layer". */
  public record LayerRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      String stockingLayerCode,
      Long stockingLayerId,
      Long revisionCount,
      Long openingRevisionCount) {}

  /** Preferred / acceptable species "Save". No revisionCount adds the species. */
  public record SpeciesSaveRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      String stockingLayerCode,
      Long stockingLayerId,
      String silvTreeSpeciesCodeNew,
      String silvTreeSpeciesCodeOld,
      String minHeight,
      Long revisionCount,
      Long openingRevisionCount) {}

  /** Preferred / acceptable species row "Delete". */
  public record SpeciesDeleteRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      Long stockingLayerId,
      String silvTreeSpeciesCode,
      Long revisionCount,
      Long openingRevisionCount) {}

  /** "Copy Layers": the shown (focus) layer into the checked layer codes. */
  public record CopyLayersRequest(
      TombstoneKeyCheck keyCheck,
      Long stockingStandardUnitId,
      Long stockingLayerId,
      List<String> copyToLayers) {}

  /** "Delete Amendment Request". */
  public record DiscardRequest(TombstoneKeyCheck keyCheck, Long openingRevisionCount) {}
}
