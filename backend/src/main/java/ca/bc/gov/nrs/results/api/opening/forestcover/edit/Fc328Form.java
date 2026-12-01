package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import java.util.List;

/**
 * The editable forest cover of RESULTS328 (legacy {@code ForestCover} / {@code ForestCoverPolygon} / {@code Layer} /
 * {@code ForestCoverLayer} / {@code ForestCoverSpecies} / {@code DamageAgent} / {@code NonMappedArea}, the session
 * state of {@code Results321OpenForestCovEditForm}; docs/legacy/business-rules-java.md §9 "Java object model").
 * The screen loads it, edits it client-side (legacy round trips) and posts it back whole on Save.
 *
 * <p>Values are the raw typed strings ("" for empty), as legacy kept them: the form-level checks
 * ({@link Fc328FormRules}) run on the text. {@code added} is legacy {@code isNew} ("added in this session"),
 * which decides emptiness and so which layers are shown, validated and written ({@link Fc328Layers}).
 */
public final class Fc328Form {

  private Fc328Form() {}

  static String nz(String s) {
    return s == null ? "" : s.trim();
  }

  /**
   * One polygon ({@code ForestCoverPolygon}).
   *
   * @param forestCoverId   the current FOREST_COVER_ID ("" for a polygon of a new forest cover); also the legacy
   *                        {@code originalForestCoverId} that keeps the spatial link on save
   * @param added           legacy {@code isNew}: created with Add Polygon / New
   * @param lastActionDate  read-only, {@code convert_to_char_trunc_time(update_timestamp)}
   * @param hasComment      read-only, any comment linked to the opening (321 GET {@code comment_ind})
   * @param stockingStandardUnitId the SU select value (STOCKING_STANDARD_UNIT_ID)
   * @param standardsUnitId the SU label, resolved by the server from the SU list
   * @param layers          the 5 x 3 layer matrix ({@code ForestCoverPolygon.layers}): row 0 = I / S / V,
   *                        rows 1-4 = 1..4 / 1S..4S / V
   */
  public record Polygon(
      String forestCoverId,
      boolean added,
      String lastActionDate,
      boolean hasComment,
      String stockingStandardUnitId,
      String standardsUnitId,
      String polygonNo,
      String polygonArea,
      String polygonNetArea,
      String referenceYear,
      String reserveTypeCode,
      String reserveObjectiveCode,
      String siteClassCode,
      String siteIndex,
      String siteIndexSourceCode,
      String stockingStatusCode,
      String stockingTypeCode,
      String treeSpeciesCode,
      String treeCoverPatternCode,
      String reEntryYear,
      boolean includeExhibitA,
      List<Nma> nonMappedAreas,
      List<LayerRow> layers) {

    public Polygon {
      forestCoverId = nz(forestCoverId);
      lastActionDate = nz(lastActionDate);
      stockingStandardUnitId = nz(stockingStandardUnitId);
      standardsUnitId = nz(standardsUnitId);
      polygonNo = nz(polygonNo);
      polygonArea = nz(polygonArea);
      polygonNetArea = nz(polygonNetArea);
      referenceYear = nz(referenceYear);
      reserveTypeCode = nz(reserveTypeCode);
      reserveObjectiveCode = nz(reserveObjectiveCode);
      siteClassCode = nz(siteClassCode);
      siteIndex = nz(siteIndex);
      siteIndexSourceCode = nz(siteIndexSourceCode);
      stockingStatusCode = nz(stockingStatusCode);
      stockingTypeCode = nz(stockingTypeCode);
      treeSpeciesCode = nz(treeSpeciesCode);
      treeCoverPatternCode = nz(treeCoverPatternCode);
      reEntryYear = nz(reEntryYear);
      nonMappedAreas = nonMappedAreas == null ? List.of() : List.copyOf(nonMappedAreas);
      layers = layers == null ? List.of() : List.copyOf(layers);
    }

    Polygon withLayers(List<LayerRow> rows) {
      return new Polygon(forestCoverId, added, lastActionDate, hasComment, stockingStandardUnitId, standardsUnitId,
          polygonNo, polygonArea, polygonNetArea, referenceYear, reserveTypeCode, reserveObjectiveCode, siteClassCode,
          siteIndex, siteIndexSourceCode, stockingStatusCode, stockingTypeCode, treeSpeciesCode, treeCoverPatternCode,
          reEntryYear, includeExhibitA, nonMappedAreas, rows);
    }

    /** Server-owned values: the SU label, the read-only polygon number / areas, the Exhibit A rule. */
    Polygon withServerValues(String suLabel, String no, String area, String netArea, boolean exhibitA) {
      return new Polygon(forestCoverId, added, lastActionDate, hasComment, stockingStandardUnitId, suLabel, no, area,
          netArea, referenceYear, reserveTypeCode, reserveObjectiveCode, siteClassCode, siteIndex,
          siteIndexSourceCode, stockingStatusCode, stockingTypeCode, treeSpeciesCode, treeCoverPatternCode,
          reEntryYear, exhibitA, nonMappedAreas, layers);
    }

    Polygon withTreeSpeciesCode(String code) {
      return new Polygon(forestCoverId, added, lastActionDate, hasComment, stockingStandardUnitId, standardsUnitId,
          polygonNo, polygonArea, polygonNetArea, referenceYear, reserveTypeCode, reserveObjectiveCode, siteClassCode,
          siteIndex, siteIndexSourceCode, stockingStatusCode, stockingTypeCode, code, treeCoverPatternCode,
          reEntryYear, includeExhibitA, nonMappedAreas, layers);
    }
  }

  /** One non-mapped area ({@code NonMappedArea}). */
  public record Nma(String nonMappedAreaId, String nonMappedArea, String stockingStatusCode, String stockingTypeCode) {
    public Nma {
      nonMappedAreaId = nz(nonMappedAreaId);
      nonMappedArea = nz(nonMappedArea);
      stockingStatusCode = nz(stockingStatusCode);
      stockingTypeCode = nz(stockingTypeCode);
    }
  }

  /**
   * One row of the layer matrix ({@code Layer}): inventory, silviculture and veteran strata, in that order.
   *
   * @param added legacy {@code Layer.isNew} (Add Layer / Convert to Multi-layer)
   */
  public record LayerRow(boolean added, List<Stratum> strata) {
    public LayerRow {
      strata = strata == null ? List.of() : List.copyOf(strata);
    }
  }

  /**
   * One stratum ({@code ForestCoverLayer}).
   *
   * @param layerCode   FOREST_COVER_LAYER_CODE; positional, set by the server ({@link Fc328Layers#CODES})
   * @param added       legacy {@code isNew} (Add Silviculture Layer, Add Layer, golayer)
   * @param deleted     legacy {@code deletedLayer} (Delete Layer, or a missing layer of a loaded polygon)
   * @param layerId     the loaded FOREST_COVER_LAYER_ID ("" when not from the database); a loaded stratum is never
   *                    empty, as legacy's layerId / description made it non-empty
   * @param totalStems  "Stems/ha Total"; read-only on the silviculture stratum (always NULL there, CR731)
   */
  public record Stratum(
      String layerCode,
      boolean added,
      boolean deleted,
      String layerId,
      String crownClosure,
      String basalArea,
      String totalStems,
      String totalWellSpaced,
      String wellSpaced,
      String freeGrowingStems,
      List<Species> species,
      List<Damage> damageAgents) {

    public Stratum {
      layerCode = nz(layerCode);
      layerId = nz(layerId);
      crownClosure = nz(crownClosure);
      basalArea = nz(basalArea);
      totalStems = nz(totalStems);
      totalWellSpaced = nz(totalWellSpaced);
      wellSpaced = nz(wellSpaced);
      freeGrowingStems = nz(freeGrowingStems);
      species = species == null ? List.of() : List.copyOf(species);
      damageAgents = damageAgents == null ? List.of() : List.copyOf(damageAgents);
    }

    /** A blank stratum with its positional code ({@code new ForestCoverLayer()} + code). */
    static Stratum blank(String code) {
      return new Stratum(code, false, false, "", "", "", "", "", "", "", List.of(), List.of());
    }

    Stratum withCode(String code) {
      return new Stratum(code, added, deleted, layerId, crownClosure, basalArea, totalStems, totalWellSpaced,
          wellSpaced, freeGrowingStems, species, damageAgents);
    }

    Stratum withDeleted(boolean d) {
      return new Stratum(layerCode, added, d, layerId, crownClosure, basalArea, totalStems, totalWellSpaced,
          wellSpaced, freeGrowingStems, species, damageAgents);
    }
  }

  /** One species row ({@code ForestCoverSpecies}): order, code, %, average age, average height. */
  public record Species(String order, String speciesCode, String speciesPercent, String age, String height) {
    public Species {
      order = nz(order);
      speciesCode = nz(speciesCode);
      speciesPercent = nz(speciesPercent);
      age = nz(age);
      height = nz(height);
    }
  }

  /** One damage agent row ({@code DamageAgent}): agent code, % and area. */
  public record Damage(String damageAgentCode, String damagePercent, String area) {
    public Damage {
      damageAgentCode = nz(damageAgentCode);
      damagePercent = nz(damagePercent);
      area = nz(area);
    }
  }
}
