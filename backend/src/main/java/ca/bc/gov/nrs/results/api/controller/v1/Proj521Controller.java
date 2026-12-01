package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.projects.Proj521Service;
import ca.bc.gov.nrs.results.api.projects.SilvProjectRow;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS521 Opening Projects (legacy {@code /results521OpeningProjectsAction}, opening tab 5). Read-only; gated by
 * the screen action and the WebADE DB action of {@code RESULTS_521_OPENING_PROJ_LIST.GET}.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening projects", description = "RESULTS521 Opening Projects")
public class Proj521Controller {

  private final Proj521Service service;
  private final UserContextService users;

  public Proj521Controller(Proj521Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/projects")
  @PreAuthorize("@webade.can('RESULTS521OPENINGPROJECTSACTION')"
      + " and @webade.can('RESULTS_521_OPENING_PROJ_LIST.GET')")
  @Operation(summary = "RESULTS521: the projects with an activity on the opening")
  public List<SilvProjectRow> list(@PathVariable long openingId) {
    return service.list(openingId, users.current());
  }
}
