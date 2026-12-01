package ca.bc.gov.nrs.results.api.opening.inquiry;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.security.UserContext;
import org.junit.jupiter.api.Test;

/** 301 / 302 "Include Exhibit A Spatial": CREATE_OPENING_GEOMETRY through the shared geometry port. */
class ExhibitAGeometryTest {

  @Test
  void delegatesToTheSharedOpeningVariantWithTheUser() {
    ExhibitASpatial spatial = mock(ExhibitASpatial.class);
    UserContext user = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
    new ExhibitAGeometry(spatial).createOpeningGeometry(42L, user);
    verify(spatial).createOpeningGeometry(42L, "IDIR\\JSMITH");
  }
}
