package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.security.UserContext;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_WOODLOT_EXHIBIT_A.CREATE_OPENING_GEOMETRY} (body V9.00902), used by 301 Save and 302 Save when
 * "Include Exhibit A Spatial" is checked: copy the prime block's FTA Exhibit A polygon ({@code CUT_BLOCK_GEOM})
 * into {@code OPENING_GEOMETRY}, with the {@code RESULTS_OG_AR_IUD_TRG} geometry audit. Delegates to the shared
 * {@link ExhibitASpatial} (package {@code geometry}), which holds all four variants.
 */
@Component
public class ExhibitAGeometry {

  private final ExhibitASpatial spatial;

  public ExhibitAGeometry(ExhibitASpatial spatial) {
    this.spatial = spatial;
  }

  /**
   * {@code GET_CUT_BLOCK_GEOMETRY} then the add/change. No row is {@code ExhibitA.NoGeometry}, more than one
   * {@code ExhibitA.TooManyRecords}.
   */
  public void createOpeningGeometry(long openingId, UserContext user) {
    spatial.createOpeningGeometry(openingId, user.userId());
  }
}
