package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.util.List;

/**
 * The RESULTS311 writes, as the legacy forms posted them. Every request carries the key check
 * ({@code useOpening().keyCheck()}), the audit mode code or slug, and the OPENING revision count the screen
 * was loaded with (legacy {@code dataBean.p_opening_revision_count}). Field values are the typed text.
 */
public final class Su311Requests {

  private Su311Requests() {}

  /**
   * Save_Su / Add_Su then Save_Su (legacy form 0, {@code saveBean}). {@code includeExhibitAInd} is "Y" when the
   * "Include Exhibit A Spatial" box was checked ({@code p_include_exhibit_a_ind}).
   */
  public record SaveSu(
      TombstoneKeyCheck keyCheck,
      String mode,
      Integer amendmentNumber,
      Long openingRevisionCount,
      Long revisionCountSsu,
      Long stockingEcologyId,
      Long revisionCountSe,
      String standardsUnitId,
      String netArea,
      String maxAllowSoilDistPct,
      String newStandardsRegimeId,
      BecFields bec,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      String includeExhibitAInd) {

    /** Without "Include Exhibit A Spatial" ({@code p_include_exhibit_a_ind} 'N'). */
    public SaveSu(TombstoneKeyCheck keyCheck, String mode, Integer amendmentNumber, Long openingRevisionCount,
        Long revisionCountSsu, Long stockingEcologyId, Long revisionCountSe, String standardsUnitId, String netArea,
        String maxAllowSoilDistPct, String newStandardsRegimeId, BecFields bec, String regenObligationInd,
        String regenDelayOffsetYrs, String freeGrowEarlyOffsetYrs, String freeGrowLateOffsetYrs,
        String noRegenEarlyOffsetYrs, String noRegenLateOffsetYrs) {
      this(keyCheck, mode, amendmentNumber, openingRevisionCount, revisionCountSsu, stockingEcologyId,
          revisionCountSe, standardsUnitId, netArea, maxAllowSoilDistPct, newStandardsRegimeId, bec,
          regenObligationInd, regenDelayOffsetYrs, freeGrowEarlyOffsetYrs, freeGrowLateOffsetYrs,
          noRegenEarlyOffsetYrs, noRegenLateOffsetYrs, null);
    }
  }

  /** Delete_Su (form 0 hidden revision counts). */
  public record DeleteSu(
      TombstoneKeyCheck keyCheck,
      String mode,
      Integer amendmentNumber,
      Long openingRevisionCount,
      Long revisionCountSsu,
      Long revisionCountSe) {}

  /** Save Layer ({@code layerBean}); no revision count = the layer is added. */
  public record SaveLayer(
      TombstoneKeyCheck keyCheck,
      String mode,
      Integer amendmentNumber,
      Long openingRevisionCount,
      Long stockingLayerId,
      Long revisionCount,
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

  /** Delete Layer. */
  public record DeleteLayer(
      TombstoneKeyCheck keyCheck,
      String mode,
      Long openingRevisionCount,
      Long stockingLayerId,
      Long revisionCount) {}

  /** Convert To Multi / Convert To Single ({@code direction} MULTI or SINGLE, the button pressed). */
  public record ConvertLayers(
      TombstoneKeyCheck keyCheck,
      String mode,
      Long openingRevisionCount,
      Long stockingLayerId,
      String direction) {}

  /** Copy Layers: the shown (focus) layer into the checked layer codes. */
  public record CopyLayers(
      TombstoneKeyCheck keyCheck,
      String mode,
      Long stockingLayerId,
      List<String> copyToLayers) {}

  /** Save Preferred / Save Acceptable ({@code save*SpeciesBean}); no revision count = added. */
  public record SaveSpecies(
      TombstoneKeyCheck keyCheck,
      String mode,
      Integer amendmentNumber,
      Long openingRevisionCount,
      Long stockingLayerId,
      String silvTreeSpeciesCodeNew,
      String silvTreeSpeciesCodeOld,
      String minHeight,
      Long revisionCount) {}

  /** Delete Preferred / Delete Acceptable (the row's {@code update*SpeciesBean}). */
  public record DeleteSpecies(
      TombstoneKeyCheck keyCheck,
      String mode,
      Long openingRevisionCount,
      Long stockingLayerId,
      String silvTreeSpeciesCode,
      Long revisionCount) {}

  /** Save Comment: the rationale text and the comment id held for the SU in this visit (legacy container). */
  public record SaveComment(
      TombstoneKeyCheck keyCheck,
      String mode,
      Integer amendmentNumber,
      Long revisionCountSsu,
      Long silvicultureCommentId,
      String commentText) {}
}
