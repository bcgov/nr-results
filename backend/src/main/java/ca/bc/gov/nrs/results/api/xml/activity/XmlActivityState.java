package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.DamageRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.NonMapRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SubmittedGeometry;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.TenureRow;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * This area's per-opening state ({@link ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork#attachment}): the
 * {@code RESULTS_ACCUMU_SILVIC_TEMP}, {@code _PLANT_TEMP}, {@code _POLYGON_TEMP}, {@code _NONMAP_TEMP},
 * {@code _LAYER_TEMP}, {@code _SPECIES_TEMP}, {@code _DAMAGE_TEMP} rows and their {@code RESULTS_XML_GEOMETRY_TEMP}
 * rows. Public so the submission infrastructure can read the render targets (phase 10, §11.1).
 */
public final class XmlActivityState {

  final List<SilvicRow> silvic = new ArrayList<>();
  final List<PlantRow> plants = new ArrayList<>();
  final List<PolygonRow> polygons = new ArrayList<>();
  final List<NonMapRow> nonMaps = new ArrayList<>();
  final List<LayerRow> layers = new ArrayList<>();
  final List<SpeciesRow> species = new ArrayList<>();
  final List<DamageRow> damages = new ArrayList<>();
  final Map<Long, SubmittedGeometry> polygonGeometries = new LinkedHashMap<>();
  /** {@code RESULTS_ACCUMU_TENURE_TEMP} (re-derived, lazily). */
  List<TenureRow> tenures;

  /** The forest cover temp rows as {@link FcAccumulation} (the shared validator / processor input). */
  FcAccumulation forestCover(FcAccumulation.FcContext ctx) {
    return new FcAccumulation(ctx, polygons, nonMaps, layers, species, damages, polygonGeometries);
  }

  /** The accumulated disturbances and activities, in accumulate order. */
  public List<SilvicRow> silvicRows() {
    return Collections.unmodifiableList(silvic);
  }

  /**
   * Phase 10 (§11.1): the activities and disturbances with geometry, one map image / render message each
   * ({@code RESULTS_MAP_IMAGE.InitializeATUImage}) after a successful post.
   */
  public List<Long> spatialActivityIds() {
    return silvic.stream().filter(r -> r.spatialPresent() && r.activityTreatmentUnitId() != null)
        .map(SilvicRow::activityTreatmentUnitId).distinct().toList();
  }

  /** Phase 10 (§11.1): forest cover polygons were submitted (one {@code InitializeFCImage} message). */
  public boolean forestCoverSubmitted() {
    return !polygons.isEmpty();
  }
}
