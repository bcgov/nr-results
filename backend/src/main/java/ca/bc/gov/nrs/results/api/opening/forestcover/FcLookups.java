package ca.bc.gov.nrs.results.api.opening.forestcover;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The database reads of {@code RESULTS_FOR_COVER_VALIDATION} (body V9.00862), so the rules can run over an in-memory
 * {@link FcAccumulation}. Implemented by {@link FcCoreDao}.
 */
public interface FcLookups {

  /** Code tables the rules check with {@code effective_date <= SYSDATE AND expiry_date >= SYSDATE}. */
  enum CodeTable {
    SILV_RESERVE_CODE, SILV_RESERVE_OBJECTIVE_CODE, SITE_INDEX_SOURCE_CODE, TREE_COVER_PATTERN_CODE,
    STOCKING_STATUS_CODE, STOCKING_TYPE_CODE, FOREST_COVER_LAYER_CODE, TREE_SPECIES_CODE, SILV_DAMAGE_AGENT_CODE
  }

  /** {@code SELECT COUNT('X') FROM <table> WHERE <table> = :code AND <effective>} &gt; 0 (NULL code: false). */
  boolean codeEffective(CodeTable table, String code);

  /** {@code STOCKING_STATUS_TYPE_XREF} has the pair (a NULL on either side never matches). */
  boolean statusTypeXref(String stockingStatusCode, String stockingTypeCode);

  /** {@code is_spatial_only} join: {@code FOREST_COVER} rows with the opening and {@code TRIM(silv_polygon_no)}. */
  long existingPolygonCount(long openingId, String polygonNo);

  /** {@code reference_cur}: {@code FOREST_COVER.reference_year} of the opening's rows with this polygon number. */
  List<Integer> existingReferenceYears(long openingId, String polygonNo);

  /** {@code c_opening_category}: the opening's {@code OPEN_CATEGORY_CODE}; empty when the opening does not exist. */
  Optional<String> openingCategory(long openingId);

  /** {@code is_category_plan}: {@code OPEN_CATEGORY_SITE_PLAN_CODE} has the category. */
  boolean isCategoryPlan(String openCategoryCode);

  /** {@code RESULTS_DIST_RECORD_COUNT(opening, TRUE)}; online the temp parts are empty: DN activities. */
  long disturbanceCount(long openingId);

  /** {@code RESULTS_GET_SPATIAL_RQRD_DATE(category, 'OPENING')}; NULL when none. */
  LocalDate spatialRequiredDate(String openCategoryCode, String businessAreaDescription);

  /** {@code c_open_area}: the prime {@code CUT_BLOCK_OPEN_ADMIN.opening_gross_area} (first row), NULL when none. */
  BigDecimal primeOpeningGrossArea(long openingId);

  /** {@code standard_unit_cur} (the table half): SSU ids of the opening with this SU label. */
  List<Long> ssuIds(long openingId, String standardsUnitId);

  /** {@code TRUNC(SYSDATE)} on the database. */
  LocalDate today();
}
