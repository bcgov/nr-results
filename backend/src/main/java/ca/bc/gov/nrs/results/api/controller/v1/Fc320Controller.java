package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc320Service;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc320Summary;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS320 Forest Cover Summary ({@code /results320ForestCovSummAction}). Read-only; gated by
 * the screen entry action (VIEW..ADMIN). Delete Forest Cover is ForestCoverDeleteController.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening forest cover", description = "RESULTS320 / 321 / 329 forest cover views")
public class Fc320Controller {

  private final Fc320Service service;
  private final UserContextService users;

  public Fc320Controller(Fc320Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/forest-cover")
  @PreAuthorize("@webade.can('" + Fc320Service.SCREEN + "')")
  @Operation(summary = "Forest cover summary grid and link enablement (RESULTS_320_FOREST_COV_SUMM GET)")
  public Fc320Summary get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }
}
