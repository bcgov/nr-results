package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import java.util.List;

/**
 * RESULTS321 Forest Cover Detail: one polygon of the current (or an archived) forest cover with
 * the pager over all polygons. Texts as legacy displayed them ({@code ""} for NULL).
 *
 * @param landStatusDate   the archived forest cover's day (YYYY-MM-DD), "" for the current one
 * @param historical       the archive tables were read (legacy: a date was given and
 *                         {@code RESULTS_GET_FOREST_COVER_IND} was not 'C')
 * @param polygons         every polygon of the (current or archived) forest cover, the pager's list
 *                         ({@code ORDER BY silv_polygon_no, stocking_standard_unit_id})
 * @param index            the polygon shown (0-based), -1 when there are none ("No records found.")
 * @param resultSetChanged legacy "The result set has changed since your last transaction."
 *                         ({@code results.web.error.usr.result_set_changed}): the list size differs from
 *                         the one the pager was on, or the requested index is past the end
 * @param editEnabled      {@code Results321OpenForestCovForm.getSaveFCEnabled}: the Edit link
 * @param nonMappedAreas   the shown polygon's non-mapped areas (RESULTS_321_SUB_NON_MAPPED)
 * @param layers           the 11 legacy layers in screen order, each with its show flag and rows
 */
public record Fc321Detail(
    String landStatusDate,
    boolean historical,
    List<Polygon> polygons,
    int index,
    boolean resultSetChanged,
    boolean editEnabled,
    List<NonMappedArea> nonMappedAreas,
    List<Layer> layers) {

  public Fc321Detail {
    polygons = polygons == null ? List.of() : List.copyOf(polygons);
    nonMappedAreas = nonMappedAreas == null ? List.of() : List.copyOf(nonMappedAreas);
    layers = layers == null ? List.of() : List.copyOf(layers);
  }

  /**
   * One row of the {@code RESULTS_321_OPEN_FOREST_COV.GET} cursor (bean {@code Results321OpenForestCovBean}).
   * The descriptive columns are {@code code || ' - ' || description} ("" when the code is NULL).
   *
   * @param commentInd             "Yes" when any comment is linked to the opening (no type filter), else "No"
   * @param lastActionDate         {@code convert_to_char_trunc_time(update_timestamp)}
   * @param stockingStandardUnitId STOCKING_STANDARD_UNIT_ID
   * @param standardsUnitId        SU label (STANDARDS_UNIT_ID)
   */
  public record Polygon(
      String commentInd,
      String lastActionDate,
      String stockingStandardUnitId,
      long forestCoverId,
      String silvPolygonNo,
      String silvPolygonArea,
      String silvPolygonNetArea,
      String referenceYear,
      String reentryYear,
      String siteIndex,
      String stockingStatus,
      String stockingType,
      String silvReserve,
      String silvReserveObjective,
      String treeCoverPattern,
      String siteClass,
      String treeSpecies,
      String siteIndexSource,
      String stockingStatusCode,
      String stockingTypeCode,
      String silvReserveCode,
      String silvReserveObjectiveCode,
      String treeCoverPatternCode,
      String siteClassCode,
      String treeSpeciesCode,
      String siteIndexSourceCode,
      String standardsUnitId) {}

  /** RESULTS_321_SUB_NON_MAPPED row: Id, Area, Status, Type. */
  public record NonMappedArea(String nonMappedAreaId, String nonMappedArea, String stockingStatusCode,
      String stockingTypeCode) {}

  /** RESULTS_321_SUB_SPECIES row; {@code treeSpecies} is {@code code || ' - ' || description}. */
  public record Species(String forestLayer, String speciesOrder, String treeSpecies, String treeSpeciesPct,
      String avgAge, String avgHeight) {}

  /** RESULTS_321_SUB_DAMAGE_AGENT row; {@code silvDamageAgent} is {@code code || ' - ' || description}. */
  public record DamageAgent(String forestLayer, String silvDamageAgent, String incidencePct, String incidenceArea) {}

  /**
   * RESULTS_321_SUB_LAYER row (Crown Closure, Basal Area, the stems; Total Stems "" for
   * silviculture layers, CR731).
   */
  public record LayerValues(String forestCoverLayerId, String layerDescription, String forestLayer,
      String basalArea, String crownClosurePct, String totalStemsPerHa, String wellSpacedStemsPerHa,
      String totalWellSpacedStemsPerHa, String freeGrowingStemsPerHa) {}

  /**
   * One of the 11 layer sections of {@code results321OpenForestCov.jsp}
   * ({@code Results321OpenForestCovForm.initLayers}). {@code show} is legacy {@code setLayerFlags}:
   * a species, layer or damage row has this layer code (case-insensitive). The rows are the ones
   * {@code results321Layer.jsp} printed under the section (exact code match).
   *
   * @param code        I, 1, 1S, 2, 2S, 3, 3S, 4, 4S, S, V
   * @param description the legacy section label (e.g. "Inventory Layer")
   */
  public record Layer(String code, String description, boolean show, List<LayerValues> values,
      List<Species> species, List<DamageAgent> damageAgents) {

    public Layer {
      values = values == null ? List.of() : List.copyOf(values);
      species = species == null ? List.of() : List.copyOf(species);
      damageAgents = damageAgents == null ? List.of() : List.copyOf(damageAgents);
    }
  }
}
