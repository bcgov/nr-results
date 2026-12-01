package ca.bc.gov.nrs.results.api.opening.forestcover;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * The forest cover submission after the accumulate step: what legacy held in the {@code RESULTS_ACCUMU_POLYGON_TEMP},
 * {@code _NONMAP_TEMP}, {@code _LAYER_TEMP}, {@code _SPECIES_TEMP} and {@code _DAMAGE_TEMP} global temporary tables
 * (plus {@code RESULTS_XML_SUBMISSION_TEMP} as {@link FcContext}), in memory. Built by {@link FcAccumulator}, read by
 * {@link FcValidator} and {@link FcProcessor}. Values are already normalised as the temp columns stored them: codes
 * upper-cased where the accumulate procedure did, numbers rounded to the column scale, empty strings NULL.
 *
 * <p>docs/legacy/plsql-catalog.md §2.7 "Online forest cover save orchestration"; docs/legacy/esf-submissions.md §6
 * "ACCUMULATE_POLYGON" .. "ACCUMULATE_DAMAGE".
 */
public record FcAccumulation(
    FcContext context,
    List<PolygonRow> polygons,
    List<NonMapRow> nonMaps,
    List<LayerRow> layers,
    List<SpeciesRow> species,
    List<DamageRow> damages,
    Map<Long, SubmittedGeometry> submittedGeometries) {

  public FcAccumulation {
    polygons = List.copyOf(polygons);
    nonMaps = List.copyOf(nonMaps);
    layers = List.copyOf(layers);
    species = List.copyOf(species);
    damages = List.copyOf(damages);
    submittedGeometries = submittedGeometries == null ? Map.of() : Map.copyOf(submittedGeometries);
  }

  /** An accumulation without submitted (GML) geometry: the online save. */
  public FcAccumulation(FcContext context, List<PolygonRow> polygons, List<NonMapRow> nonMaps, List<LayerRow> layers,
      List<SpeciesRow> species, List<DamageRow> damages) {
    this(context, polygons, nonMaps, layers, species, damages, Map.of());
  }

  /**
   * The {@code RESULTS_XML_GEOMETRY_TEMP} row of a polygon of an XML submission ({@link GeometrySource#SUBMITTED}),
   * with the feature's {@code mof:spatialMetaData}: the geometry stays WKT until the database builds it
   * ({@code SDO_GEOMETRY(TO_CLOB(:wkt), :srid)}).
   */
  public record SubmittedGeometry(String wkt, int srid, String captureMethodCode, String dataSourceCode,
      LocalDate observationDate, String dataQualityComment) {
  }

  /** Where a polygon's spatial comes from ({@code RESULTS_XML_GEOMETRY_TEMP} row or none). */
  public enum GeometrySource {
    /** No geometry ({@code spatial_present_ind = 'N'}). */
    NONE,
    /** Online: the stored {@code FOREST_COVER_GEOMETRY} of the polygon's original id (321 ACCUMULATE_POLYGON). */
    ORIGINAL,
    /** Online: the prime block's FTA Exhibit A polygon ({@code GET_CUT_BLOCK_GEOMETRY}). */
    EXHIBIT_A,
    /** XML submission (phase 9): the submitted GML polygon, in {@link FcAccumulation#submittedGeometries()}. */
    SUBMITTED
  }

  /**
   * One {@code RESULTS_ACCUMU_POLYGON_TEMP} row.
   *
   * @param draftIndex             position in the draft (for the result ids)
   * @param forestCoverId          {@code FC_SEQ.NEXTVAL}, or the existing id of a spatial-only polygon
   * @param stockingStandardUnitId the SU label resolved for the opening (NULL when not found)
   * @param standardsUnitId        the SU label, upper case
   * @param silvPolygonArea        as submitted (NUMBER(7,1)); see {@link #area()} for the NVL with the geometry
   * @param treeSpeciesCode        online only (CR731), as entered
   * @param geometrySource         where the spatial comes from
   * @param geometryForestCoverId  for {@link GeometrySource#ORIGINAL}: the stored polygon to copy from
   * @param geometryArea           {@code get_feature_area(geometry, 1)}; NULL without geometry
   */
  public record PolygonRow(
      int draftIndex,
      long openingId,
      long forestCoverId,
      Long stockingStandardUnitId,
      String standardsUnitId,
      String silvPolygonNo,
      BigDecimal silvPolygonArea,
      Integer referenceYear,
      String silvReserveCode,
      String silvReserveObjectiveCode,
      BigDecimal siteIndex,
      String siteIndexSourceCode,
      String treeCoverPatternCode,
      Integer reentryYear,
      String stockingStatusCode,
      String stockingTypeCode,
      Long resultsSubmissionId,
      String submittedBy,
      String treeSpeciesCode,
      GeometrySource geometrySource,
      Long geometryForestCoverId,
      BigDecimal geometryArea,
      boolean includeExhibitA) {

    /** {@code spatial_present_ind = 'Y'}. */
    public boolean spatialPresent() {
      return geometrySource != GeometrySource.NONE;
    }

    /** {@code NVL(p.silv_polygon_area, results_spatial_util.get_feature_area(geom.geometry, 1))}. */
    public BigDecimal area() {
      return silvPolygonArea != null ? silvPolygonArea : geometryArea;
    }
  }

  /** One {@code RESULTS_ACCUMU_NONMAP_TEMP} row (id as given, codes upper case). */
  public record NonMapRow(long forestCoverId, String nonMappedAreaId, BigDecimal nonMappedArea,
      String stockingStatusCode, String stockingTypeCode) {
  }

  /** One {@code RESULTS_ACCUMU_LAYER_TEMP} row ({@code FCLR_SEQ} id; layer code as given, not upper-cased). */
  public record LayerRow(long forestCoverId, long forestCoverLayerId, String forestCoverLayerCode,
      BigDecimal crownClosurePct, BigDecimal totalStemsPerHa, BigDecimal totalWellSpacedStemsPerHa,
      BigDecimal wellSpacedStemsPerHa, BigDecimal freeGrowingStemsPerHa, BigDecimal basalArea,
      String submittedBy) {
  }

  /** One {@code RESULTS_ACCUMU_SPECIES_TEMP} row ({@code species_order = MAX + 1} within the layer). */
  public record SpeciesRow(long forestCoverId, long forestCoverLayerId, String treeSpeciesCode,
      BigDecimal treeSpeciesPct, BigDecimal avgAge, BigDecimal avgHeight, int speciesOrder, String submittedBy) {
  }

  /** One {@code RESULTS_ACCUMU_DAMAGE_TEMP} row ({@code FR_SEQ} id, agent upper case). */
  public record DamageRow(long forhealthRsltId, long forestCoverId, long forestCoverLayerId, long openingId,
      String silvDamageAgentCode, BigDecimal incidencePct, BigDecimal incidenceArea, String submittedBy) {
  }

  /**
   * {@code RESULTS_XML_SUBMISSION_TEMP} (and, for an ESF submission, the opening / standards temp tables the
   * forest cover rules read). Online ({@link #online}) only the submitter is set.
   *
   * @param submittedBy               {@code submitted_by} (the user id)
   * @param resultsSubmissionId       NULL online; the ESF submission id in phase 9
   * @param submissionDate            {@code TRUNC(submission_timestamp)}; NULL = today (database date)
   * @param openingActionCode         {@code RESULTS_ACCUMU_OPENING_TEMP.action_code} (NULL online)
   * @param submittedOpenCategoryCode {@code RESULTS_ACCUMU_OPENING_TEMP.open_category_code} (NULL online)
   * @param submittedOpeningGrossArea {@code NVL(opening temp gross area, geometry area)} (NULL online)
   * @param submittedStandards        {@code RESULTS_ACCUMU_STANDARDS_TEMP}: SU label (upper case) to SSU id
   *                                  (empty online)
   * @param submittedOpeningRow       {@code RESULTS_ACCUMU_OPENING_TEMP} has a row (the XML opening has an
   *                                  {@code OpeningDefinition}), even when its category is NULL: {@code sub_cur}
   *                                  row (1) then wins over the stored opening (false online)
   */
  public record FcContext(
      String submittedBy,
      Long resultsSubmissionId,
      LocalDate submissionDate,
      String openingActionCode,
      String submittedOpenCategoryCode,
      BigDecimal submittedOpeningGrossArea,
      Map<String, Long> submittedStandards,
      boolean submittedOpeningRow) {

    public FcContext {
      submittedStandards = submittedStandards == null ? Map.of() : Map.copyOf(submittedStandards);
    }

    /** Without an opening temp row unless a submitted category says otherwise (online and older callers). */
    public FcContext(String submittedBy, Long resultsSubmissionId, LocalDate submissionDate, String openingActionCode,
        String submittedOpenCategoryCode, BigDecimal submittedOpeningGrossArea, Map<String, Long> submittedStandards) {
      this(submittedBy, resultsSubmissionId, submissionDate, openingActionCode, submittedOpenCategoryCode,
          submittedOpeningGrossArea, submittedStandards, submittedOpenCategoryCode != null);
    }

    /** {@code ForestCoverStore.clearTempTables}: {@code USER_SUBMISSION_DATA(NULL, user, ...)}. */
    public static FcContext online(String userId) {
      return new FcContext(userId, null, null, null, null, null, Map.of());
    }

    public boolean onlineSave() {
      return resultsSubmissionId == null;
    }
  }
}
