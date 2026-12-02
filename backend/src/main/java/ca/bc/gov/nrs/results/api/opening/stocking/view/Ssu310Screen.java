package ca.bc.gov.nrs.results.api.opening.stocking.view;

import java.util.List;

/**
 * RESULTS310 Stocking Standards: what {@code RESULTS_310_STOCKING_STDS.MAINLINE('GET')}
 * returned for an opening (nr-mof-db {@code PACKAGE_BODIES/V9.00800__RESULTS_310_STOCKING_STDS.sql},
 * local {@code get}), plus the per-SU flag legacy computed from the RESULTS325 milestones.
 * Texts are as legacy displayed them ({@code ""} for NULL).
 *
 * @param openingStatusCode    OPENING.OPENING_STATUS_CODE at load time (the buttons' status rules)
 * @param approveDate          {@code p_approve_date} (YYYY-MM-DD)
 * @param openingRevisionCount {@code p_revision_count_op}: send it back on Submit Amendment
 * @param spatialRequiredInd   {@code p_spatial_required_ind}: 'Y' when RESULTS_IS_SPATIAL_REQUIRED
 * @param units                one per SU, ordered by STANDARDS_UNIT_ID (the 310 pager walks this list)
 */
public record Ssu310Screen(
    String openingStatusCode,
    String approveDate,
    Long openingRevisionCount,
    String spatialRequiredInd,
    List<Ssu310Unit> units) {

  public Ssu310Screen {
    units = units == null ? List.of() : List.copyOf(units);
  }
}
