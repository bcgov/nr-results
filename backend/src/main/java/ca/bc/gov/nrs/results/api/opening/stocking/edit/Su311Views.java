package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * What RESULTS311 shows (legacy {@code RESULTS_311_APP_VAR.GET}, {@code RESULTS_311_SUB_LAYERS.GET},
 * {@code RESULTS_311_SUB_SPECIES.GET}). Numbers are text as the screen showed them; '' for NULL.
 */
public final class Su311Views {

  private Su311Views() {}

  /**
   * The screen.
   *
   * @param mode                 effective audit code (after the MIN to SPA upgrade)
   * @param modeSlug             the same as the route's {@code ?mode=} value
   * @param pageTitle            {@code getPageTitle()}
   * @param approveDate          OPENING.APPROVE_DATE 'YYYY-MM-DD' or ''
   * @param spatialRequired      {@code RESULTS_IS_SPATIAL_REQUIRED(opening, category, approve date, SYSDATE)}
   * @param orgUnitName          {@code sil_get_org_unit_code || ' - ' || sil_get_org_desc} of the tombstone org unit
   * @param units                every SU of the opening, ordered by SU (the legacy pager list)
   * @param selected             the SU shown, or null (none, or none asked for)
   * @param amendmentNumber      the SPA amendment number the next save passes back (legacy session value)
   * @param savedCommentId       after Save Comment: the rationale comment id now held for the SU (legacy container)
   */
  public record Screen(
      long openingId,
      String mode,
      String modeSlug,
      String pageTitle,
      String openingStatusCode,
      Long openingRevisionCount,
      String approveDate,
      boolean spatialRequired,
      String openCategoryCode,
      String orgUnitName,
      String clientName,
      List<UnitRow> units,
      Unit selected,
      Integer amendmentNumber,
      Long savedCommentId,
      List<UiMessage> messages) {

    public Screen withMessages(List<UiMessage> m) {
      return new Screen(openingId, mode, modeSlug, pageTitle, openingStatusCode, openingRevisionCount, approveDate,
          spatialRequired, openCategoryCode, orgUnitName, clientName, units, selected, amendmentNumber,
          savedCommentId, m);
    }

    public Screen withAmendment(Integer n, Long commentId) {
      return new Screen(openingId, mode, modeSlug, pageTitle, openingStatusCode, openingRevisionCount, approveDate,
          spatialRequired, openCategoryCode, orgUnitName, clientName, units, selected, n, commentId, messages);
    }
  }

  /** One SU of the opening (legacy list cursor item). */
  public record UnitRow(long stockingStandardUnitId, String standardsUnitId, String standardsRegimeId) {}

  /** The SU shown (list cursor item + GET OUT parameters for that SU + its layers and species). */
  public record Unit(
      long stockingStandardUnitId,
      String standardsUnitId,
      String netArea,
      String expiryDate,
      String maxAllowSoilDistPct,
      String commentYn,
      List<FspLink> fspLinks,
      String standardsRegimeId,
      String standardsRegimeName,
      String varianceInd,
      String standardsObjective,
      String geographicDescription,
      String additionalStandards,
      BecFields bec,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      String regenDeclaredDate,
      String freeGrowDeclaredDate,
      String noRegenDeclaredDate,
      long revisionCountSsu,
      Long stockingEcologyId,
      Long revisionCountSe,
      String stdsRegimeIdDisplayOnly,
      String regenDate,
      List<Layer> layers) {}

  /** One STOCKING_LAYER row with its preferred and acceptable species (ordered by species_order). */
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
      long revisionCount,
      List<Species> preferred,
      List<Species> acceptable) {}

  /** {@code RESULTS_311_SUB_SPECIES.GET}: code, {@code code||' - '||UPPER(description)}, min height, revision. */
  public record Species(String silvTreeSpeciesCode, String speciesDescription, String minHeight, long revisionCount) {}

  /** FSP id and {@code RESULTS_FSP_AMD_NUM} ("0" when none, as Java's getInt read NULL). */
  public record FspLink(String fspId, String amendmentNumber) {}

  /**
   * {@code StandardsManager.getStandardsData} values {@code processStandardResults} copies on the RESULTS501
   * return (and {@code handleSaveSu} on Save).
   */
  public record Regime(
      String standardsRegimeId,
      String standardsRegimeName,
      String regenObligationInd,
      String regenDelayOffsetYrs,
      String freeGrowEarlyOffsetYrs,
      String freeGrowLateOffsetYrs,
      String noRegenEarlyOffsetYrs,
      String noRegenLateOffsetYrs,
      String additionalStandards) {}
}
