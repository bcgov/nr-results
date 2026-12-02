package ca.bc.gov.nrs.results.api.xml.pipeline;

/**
 * Stocking standards and milestones (docs/legacy/esf-submissions.md §6 ACCUMULATE_STANDARDS, _LAYER, _LAYER_SPP,
 * ACCUMULATE_MILESTONE; §7 D.7-D.10; §9 C.5 process_standards, C.8b process_milestone). Implemented in phase 9
 * (STANDARDS agent). Same error contract as {@link XmlOpeningArea}.
 */
public interface XmlStandardsArea {

  /** ACCUMULATE_STANDARDS (+ layers, layer species) — between tenure and amalgamation accumulation; fills {@link XmlOpeningWork#ssuIdsByLabel} and {@link XmlOpeningWork#standardsSpatialOnly}. */
  void accumulateStandards(XmlOpeningWork w);

  /** ACCUMULATE_MILESTONE (each) — after disturbances, before activities and polygons (OpeningCOP.accumulate). */
  void accumulateMilestones(XmlOpeningWork w);

  /** VALIDATE_STANDARDS (D.7, D.9, D.10) and VALIDATE_MILESTONES (D.8); called by {@link XmlOpeningArea#validate}. */
  void validate(XmlOpeningWork w);

  /** C.5 process_standards; called by {@link XmlOpeningArea#processOpening}. */
  void processStandards(XmlOpeningWork w);

  /** C.8b process_milestone. */
  void processMilestones(XmlOpeningWork w);
}
