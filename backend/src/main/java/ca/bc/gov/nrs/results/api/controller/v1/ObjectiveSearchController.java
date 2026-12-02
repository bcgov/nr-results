package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.objective.ObjectiveSearchRequest;
import ca.bc.gov.nrs.results.api.search.objective.ObjectiveSearchRow;
import ca.bc.gov.nrs.results.api.search.objective.ObjectiveSearchService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS120 Objective Search (menu screen and RESULTS317 searchObjective1/2/3
 * lookup). The header form posts submitAction, so legacy checked only the
 * base action RESULTS120OBJECTIVESEARCHACTION (docs/legacy/screens.md 0.7).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Objective search", description = "RESULTS120 Objective Search")
public class ObjectiveSearchController {

  private final ObjectiveSearchService service;

  public ObjectiveSearchController(ObjectiveSearchService service) {
    this.service = service;
  }

  @PostMapping("/objective-search")
  @PreAuthorize("@webade.can('RESULTS120OBJECTIVESEARCHACTION')")
  @Operation(summary = "Search base / objective pairs; 50 per page")
  public PagedResult<ObjectiveSearchRow> search(@RequestBody ObjectiveSearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page);
  }
}
