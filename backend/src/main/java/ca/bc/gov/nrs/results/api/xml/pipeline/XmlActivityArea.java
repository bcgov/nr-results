package ca.bc.gov.nrs.results.api.xml.pipeline;

/**
 * Disturbances, silviculture activities, planting and forest cover (docs/legacy/esf-submissions.md §6
 * ACCUMULATE_DISTURBANCE, _SILVICULTURE, _PLANT, _POLYGON, _NONMAP_AREA, _LAYER, _SPECIES, _DAMAGE; §8 E;
 * §9 C.6, C.7 + recalc_standards_from_geom). Reuses opening.activity (RESULTS_ATU core) and opening.forestcover
 * (FcAccumulator / FcValidator / FcProcessor). Implemented in phase 9 (ACTIVITY agent). Same error contract as
 * {@link XmlOpeningArea}.
 */
public interface XmlActivityArea {

  /** ACCUMULATE_DISTURBANCE (each) — after the opening definition, before milestones (OpeningCOP.accumulate). */
  void accumulateDisturbances(XmlOpeningWork w);

  /** ACCUMULATE_SILVICULTURE (+ _PLANT), then forest cover polygons (+ NMA, layers, species, damage) — after milestones. */
  void accumulateActivitiesAndPolygons(XmlOpeningWork w);

  /** RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION when polygons are present (incl. E.11 VALIDATE_MILESTONE). */
  void validateForestCover(XmlOpeningWork w);

  /** RESULTS_ACTIVITY_VALIDATION.ACTIVITY_VALIDATION when activities or disturbances are present. */
  void validateActivities(XmlOpeningWork w);

  /** C.6a process_disturbance. */
  void processDisturbances(XmlOpeningWork w);

  /** C.6b process_silviculture (incl. planting). */
  void processSilviculture(XmlOpeningWork w);

  /** C.7 process_forest_cover, then recalc_standards_from_geom. */
  void processForestCover(XmlOpeningWork w);
}
