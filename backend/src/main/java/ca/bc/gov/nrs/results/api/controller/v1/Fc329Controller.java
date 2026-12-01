package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc329Row;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc329Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** RESULTS329 Forest Cover History ({@code /results329ForestCoverHistAction}). Read-only; VIEW..ADMIN. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening forest cover", description = "RESULTS320 / 321 / 329 forest cover views")
public class Fc329Controller {

  private final Fc329Service service;
  private final UserContextService users;

  public Fc329Controller(Fc329Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/forest-cover/history")
  @PreAuthorize("@webade.can('" + Fc329Service.SCREEN + "')")
  @Operation(summary = "Forest cover history: land status snapshots, newest first (RESULTS_329_FOREST_COVER_HIST)")
  public List<Fc329Row> history(@PathVariable long openingId) {
    return service.history(openingId, users.current());
  }
}
