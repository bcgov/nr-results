package ca.bc.gov.nrs.results.api.opening.stocking.view;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * One approved (live) stocking standard unit of an opening, as the live tables hold it:
 * {@code STOCKING_STANDARD_UNIT}, {@code STOCKING_ECOLOGY}, {@code STOCKING_LAYER},
 * {@code STOCKING_LAYER_SPECIES} and the obligations derived from {@code STOCKING_MILESTONE}
 * ({@code RESULTS_MILESTONES.DERIVE_STOCKING_STANDARD_INFO}). Values are raw column values
 * (NULL stays null); format them where they are shown. Read by {@link ApprovedSuReader}.
 *
 * @param stockingStandardUnitId         SSU.STOCKING_STANDARD_UNIT_ID (same id in {@code STOCKING_STANDARD_UNIT_AMD})
 * @param openingId                      SSU.OPENING_ID
 * @param standardsUnitId                SSU.STANDARDS_UNIT_ID (the 1-4 character "SU" label, untrimmed)
 * @param standardsRegimeId              SSU.STANDARDS_REGIME_ID
 * @param netArea                        SSU.NET_AREA
 * @param maxAllowSoilDisturbancePct     SSU.MAX_ALLOW_SOIL_DISTURBANCE_PCT
 * @param varianceInd                    SSU.VARIANCE_IND
 * @param revisionCount                  SSU.REVISION_COUNT
 * @param ecology                        the SU's STOCKING_ECOLOGY row, or null when it has none
 * @param obligations                    the derived regen / free-growing / no-regen obligations
 * @param layers                         STOCKING_LAYER rows ordered by STOCKING_LAYER_ID, each with its species
 */
public record ApprovedSu(
    long stockingStandardUnitId,
    long openingId,
    String standardsUnitId,
    Long standardsRegimeId,
    BigDecimal netArea,
    BigDecimal maxAllowSoilDisturbancePct,
    String varianceInd,
    Long revisionCount,
    Ecology ecology,
    Obligations obligations,
    List<Layer> layers) {

  public ApprovedSu {
    layers = layers == null ? List.of() : List.copyOf(layers);
  }

  /** One STOCKING_ECOLOGY row (BEC_SITE_TYPE is the Java "site series phase"). */
  public record Ecology(
      long stockingEcologyId,
      String becRegionCode,
      String bgcZoneCode,
      String bgcSubzoneCode,
      String bgcVariant,
      String bgcPhase,
      String becSiteSeries,
      String becSiteType,
      String becSeral,
      Long revisionCount) {}

  /**
   * {@code RESULTS_MILESTONES.DERIVE_STOCKING_STANDARD_INFO}: the RG / FG / NR milestone of
   * the SU (the last row of each type wins, as the loop did) and
   * {@code CALCULATE_OBLIGATION_IND} ({@code 'N'} when an NR milestone exists, else {@code 'Y'}).
   *
   * @param regenObligationInd     'Y' or 'N' (never null)
   * @param regenDelayOffsetYrs    RG.LATE_OFFSET_YEARS
   * @param regenDeclaredDate      RG.DECLARED_DATE
   * @param fgEarlyOffsetYrs       FG.EARLY_OFFSET_YEARS
   * @param fgLateOffsetYrs        FG.LATE_OFFSET_YEARS
   * @param fgDeclaredDate         FG.DECLARED_DATE
   * @param noRegenEarlyOffsetYrs  NR.EARLY_OFFSET_YEARS
   * @param noRegenLateOffsetYrs   NR.LATE_OFFSET_YEARS
   * @param noRegenDeclaredDate    NR.DECLARED_DATE
   */
  public record Obligations(
      String regenObligationInd,
      BigDecimal regenDelayOffsetYrs,
      LocalDateTime regenDeclaredDate,
      BigDecimal fgEarlyOffsetYrs,
      BigDecimal fgLateOffsetYrs,
      LocalDateTime fgDeclaredDate,
      BigDecimal noRegenEarlyOffsetYrs,
      BigDecimal noRegenLateOffsetYrs,
      LocalDateTime noRegenDeclaredDate) {}

  /** One STOCKING_LAYER row with its species ordered by SPECIES_ORDER. */
  public record Layer(
      long stockingLayerId,
      String stockingLayerCode,
      BigDecimal targetStocking,
      BigDecimal residualBasalArea,
      BigDecimal minHorizontalDistance,
      BigDecimal minPrefStockingStandard,
      BigDecimal minPostSpacing,
      BigDecimal minStockingStandard,
      BigDecimal maxPostSpacing,
      BigDecimal maxConifer,
      BigDecimal hghtRelativeToComp,
      String treeSizeUnitCode,
      Long revisionCount,
      List<Species> species) {

    public Layer {
      species = species == null ? List.of() : List.copyOf(species);
    }
  }

  /** One STOCKING_LAYER_SPECIES row ({@code preferredInd} Y = preferred, N = acceptable). */
  public record Species(
      Long speciesOrder,
      String silvTreeSpeciesCode,
      String preferredInd,
      BigDecimal minHeight,
      Long revisionCount) {}
}
