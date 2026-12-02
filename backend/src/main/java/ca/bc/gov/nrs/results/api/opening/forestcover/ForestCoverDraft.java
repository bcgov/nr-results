package ca.bc.gov.nrs.results.api.opening.forestcover;

import java.math.BigDecimal;
import java.util.List;

/**
 * A whole forest cover submission for one opening: what legacy {@code ForestCoverStore} accumulated into the
 * {@code RESULTS_ACCUMU_POLYGON/NONMAP/LAYER/SPECIES/DAMAGE_TEMP} tables before
 * {@code RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION} and {@code RESULTS_PROCESS_XML.PROCESS_FOREST_COVER}
 * (docs/legacy/plsql-catalog.md "Online forest cover save orchestration"). The save replaces every polygon of the
 * opening, so the draft carries all of them.
 *
 * <p>Contract between the RESULTS328 screen (builds it from the form, after the form-level field checks) and the
 * forest cover core ({@link ForestCoverWriter}). Codes are passed as entered; the core upper-cases them as the
 * accumulate procedures did. Empty strings are NULL. Phase 9 (XML upload) extends the polygon with geometry.
 *
 * @param openingId the opening
 * @param polygons  every polygon, in screen order
 */
public record ForestCoverDraft(long openingId, List<Polygon> polygons) {

  public ForestCoverDraft {
    polygons = polygons == null ? List.of() : List.copyOf(polygons);
  }

  /**
   * One {@code FOREST_COVER} row ({@code ACCUMULATE_POLYGON}).
   *
   * @param originalForestCoverId the polygon's current {@code FOREST_COVER_ID} (null for a new polygon); keeps the
   *                              spatial link across the save, which gives every polygon a new id
   * @param standardsUnitId       the SU label ({@code STANDARDS_UNIT_ID}), resolved to the SSU id by the core
   * @param includeExhibitA       {@code P_INCLUDE_EXHIBIT_A_IND = 'Y'}
   */
  public record Polygon(
      Long originalForestCoverId,
      String standardsUnitId,
      String polygonNo,
      BigDecimal polygonArea,
      BigDecimal polygonNetArea,
      Integer referenceYear,
      Integer reEntryYear,
      BigDecimal siteIndex,
      String reserveTypeCode,
      String reserveObjectiveCode,
      String siteIndexSourceCode,
      String treeSpeciesCode,
      String treeCoverPatternCode,
      String stockingStatusCode,
      String stockingTypeCode,
      boolean includeExhibitA,
      List<NonMappedArea> nonMappedAreas,
      List<Layer> layers) {

    public Polygon {
      nonMappedAreas = nonMappedAreas == null ? List.of() : List.copyOf(nonMappedAreas);
      layers = layers == null ? List.of() : List.copyOf(layers);
    }
  }

  /** One {@code FOREST_COVER_NON_MAPPED_AREA} row ({@code ACCUMULATE_NONMAP_AREA}). */
  public record NonMappedArea(String nonMappedAreaId, BigDecimal area, String stockingStatusCode,
      String stockingTypeCode) {
  }

  /**
   * One non-empty {@code FOREST_COVER_LAYER} stratum ({@code ACCUMULATE_LAYER}), in the order legacy accumulated
   * them.
   *
   * @param layerCode {@code FOREST_COVER_LAYER_CODE}: I, S, V, 1-4, 1S-4S
   * @param species   in species order (the order is implicit, as {@code MAX(species_order)+1})
   */
  public record Layer(
      String layerCode,
      BigDecimal crownClosurePct,
      BigDecimal basalArea,
      BigDecimal totalStemsPerHa,
      BigDecimal totalWellSpacedStemsPerHa,
      BigDecimal wellSpacedStemsPerHa,
      BigDecimal freeGrowingStemsPerHa,
      List<Species> species,
      List<DamageAgent> damageAgents) {

    public Layer {
      species = species == null ? List.of() : List.copyOf(species);
      damageAgents = damageAgents == null ? List.of() : List.copyOf(damageAgents);
    }
  }

  /** One {@code FOREST_COVER_LAYER_SPECIES} row ({@code ACCUMULATE_SPECIES}). */
  public record Species(String treeSpeciesCode, BigDecimal treeSpeciesPct, BigDecimal avgAge,
      BigDecimal avgHeight) {
  }

  /** One {@code FORHEALTH_RSLT} row ({@code ACCUMULATE_DAMAGE}). */
  public record DamageAgent(String silvDamageAgentCode, BigDecimal incidencePct, BigDecimal incidenceArea) {
  }
}
