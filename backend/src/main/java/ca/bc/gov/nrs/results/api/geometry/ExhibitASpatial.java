package ca.bc.gov.nrs.results.api.geometry;

/**
 * {@code RESULTS_WOODLOT_EXHIBIT_A} (body V9.00902): copy the prime block's FTA Exhibit A polygon
 * ({@code CUT_BLOCK_GEOM}) into a RESULTS geometry table, with the geometry audit where legacy had a trigger.
 * Runs in the caller's transaction. Every method throws
 * {@link ca.bc.gov.nrs.results.api.exception.BusinessRuleException} with
 * {@code results.web.usr.database.record.ExhibitA.NoGeometry} or {@code ...ExhibitA.TooManyRecords} when the
 * prime block has no (or more than one) Exhibit A polygon. Implemented in phase 6 (geometry work).
 */
public interface ExhibitASpatial {

  /** {@code CREATE_OPENING_GEOMETRY} into {@code OPENING_GEOMETRY} (feature class 2409). */
  void createOpeningGeometry(long openingId, String userId);

  /** {@code CREATE_SSU_GEOMETRY} into {@code STOCKING_STANDARD_GEOMETRY} (feature class 2408). */
  void createSsuGeometry(long openingId, long ssuId, String userId);

  /** {@code CREATE_SSU_AMEND_GEOMETRY} into {@code STOCKING_STANDARD_AMD_GEOMETRY} (feature class 2408). */
  void createSsuAmendGeometry(long openingId, long ssuId, String userId);

  /** {@code CREATE_FOREST_COVER_GEOMETRY} into {@code FOREST_COVER_GEOMETRY} (feature class 2067). */
  void createForestCoverGeometry(long openingId, long forestCoverId, String userId);
}
