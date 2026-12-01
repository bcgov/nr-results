package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusScreen;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS330 Land Status (legacy {@code Results330LandStatusAction}). Read-only:
 * the screen had no write button. Its data loaded on tab entry (auto-fill) and on
 * Go, both granted to VIEW, RPT, UPD, DECL, APPR and ADMIN, so the screen entry
 * action gates it.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening land status", description = "RESULTS330 Land Status")
public class OpeningLandStatusController {

  private final LandStatusService service;
  private final UserContextService users;

  public OpeningLandStatusController(LandStatusService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/land-status")
  @PreAuthorize("@webade.can('RESULTS330LANDSTATUSACTION')")
  @Operation(summary = "Land status history and the all-declared indicators of an opening (RESULTS330)")
  public LandStatusScreen get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }
}
