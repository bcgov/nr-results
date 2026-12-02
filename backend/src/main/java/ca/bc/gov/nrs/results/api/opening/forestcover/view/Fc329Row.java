package ca.bc.gov.nrs.results.api.opening.forestcover.view;

/**
 * One RESULTS329 Forest Cover History row ({@code RESULTS_329_FOREST_COVER_HIST.GET}, bean
 * {@code Results329ForestCoverHistBean}): one OPENING_LAND_STATUS snapshot, newest first. Numbers
 * as {@code ResultSet.getString} ({@code ""} for NULL: any NULL component makes the sum NULL).
 *
 * @param fcDate            {@code CONVERT_TO_CHAR_TRUNC_TIME(opening_land_status_date)}: YYYY-MM-DD, or
 *                          YYYY-MM-DD HH:MI:SS AM when not midnight
 * @param landStatusDate    the snapshot day (YYYY-MM-DD) for {@code detail?landStatusDate=}
 * @param np                NP (ha) = np_for + np_nat + np_unn
 * @param nsr               NSR (ha) = nsr_npl + nsr_pl + nsr_nat
 * @param imm               IMM (ha) = sr_art + sr_nat
 * @param other             Other (ha) = mat + nc_br
 * @param total             the sum of all ten areas
 * @param openingMapImageId FOREST_COVER_MAP_IMAGE_ID of the rendered map ("" if none)
 * @param map               'Y' when a rendered map exists, else 'N'
 * @param history           {@code RESULTS_GET_FOREST_COVER_IND}: 'H', 'C' or "" ("No Details Available")
 */
public record Fc329Row(
    String fcDate,
    String landStatusDate,
    String np,
    String nsr,
    String imm,
    String other,
    String total,
    String openingMapImageId,
    String map,
    String history) {}
