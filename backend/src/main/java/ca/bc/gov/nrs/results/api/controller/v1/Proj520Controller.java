package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.projects.Proj520Defaults;
import ca.bc.gov.nrs.results.api.projects.Proj520Request;
import ca.bc.gov.nrs.results.api.projects.Proj520Service;
import ca.bc.gov.nrs.results.api.projects.SilvProjectRow;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS520 Projects Search (legacy {@code /results520ProjectsSearchAction}), also the project lookup of
 * RESULTS317 / RESULTS105 / RESULTS525. Search needs the Search button and the WebADE DB action of
 * {@code RESULTS_520_PROJECT_SEARCH.GET}, as legacy.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/projects/search")
@Tag(name = "Projects search", description = "RESULTS520 Projects Search")
public class Proj520Controller {

  static final String A = "RESULTS520PROJECTSSEARCHACTION";

  private final Proj520Service service;
  private final UserContextService users;

  public Proj520Controller(Proj520Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/defaults")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "RESULTS520 Clear / lookup defaults: a district user's org unit and status Planned")
  public Proj520Defaults defaults() {
    return service.defaults(users.current());
  }

  @PostMapping
  @PreAuthorize("@webade.can('" + A + "/Search') and @webade.can('RESULTS_520_PROJECT_SEARCH.GET')")
  @Operation(summary = "RESULTS520 Search (RESULTS_520_PROJECT_SEARCH.GET): every matching project, one page")
  public PagedResult<SilvProjectRow> search(@RequestBody Proj520Request request) {
    return service.search(request);
  }
}
