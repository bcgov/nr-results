package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Detail;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS321 Forest Cover Detail ({@code /results321OpenForestCovAction}), read-only, current or
 * archived (land status date). Gated by the screen entry action (VIEW..ADMIN); the pager
 * buttons (first / prev / next / last) were granted with it.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening forest cover", description = "RESULTS320 / 321 / 329 forest cover views")
public class Fc321Controller {

  private final Fc321Service service;
  private final UserContextService users;

  public Fc321Controller(Fc321Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/forest-cover/detail")
  @PreAuthorize("@webade.can('" + Fc321Service.SCREEN + "')")
  @Operation(summary = "Forest cover polygons and one polygon's detail (RESULTS_321_OPEN_FOREST_COV, RESULTS_321_SUB_*)")
  public Fc321Detail detail(@PathVariable long openingId,
      @RequestParam(name = "landStatusDate", required = false) String landStatusDate,
      @RequestParam(name = "forestCoverId", required = false) Long forestCoverId,
      @RequestParam(name = "index", required = false) Integer index,
      @RequestParam(name = "expectedCount", required = false) Integer expectedCount) {
    return service.get(openingId, landStatusDate, forestCoverId, index, expectedCount, users.current());
  }
}
