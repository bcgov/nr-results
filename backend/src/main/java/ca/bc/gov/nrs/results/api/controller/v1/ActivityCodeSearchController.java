package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.activitycode.ActivityCodeSearchRequest;
import ca.bc.gov.nrs.results.api.search.activitycode.ActivityCodeSearchRow;
import ca.bc.gov.nrs.results.api.search.activitycode.ActivityCodeSearchService;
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
 * SIL67 Activity Code Search (menu screen and the searchMethod /
 * searchActivityCode lookup). Legacy WebADE action SIL67ACTIVITYCODESEARCHACTION.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Activity code search", description = "SIL67 Activity Code Search")
public class ActivityCodeSearchController {

  private final ActivityCodeSearchService service;

  public ActivityCodeSearchController(ActivityCodeSearchService service) {
    this.service = service;
  }

  @PostMapping("/activity-code-search")
  @PreAuthorize("@webade.can('SIL67ACTIVITYCODESEARCHACTION')")
  @Operation(summary = "List base/technique/method combinations for a base; 50 per page")
  public PagedResult<ActivityCodeSearchRow> search(@RequestBody ActivityCodeSearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page);
  }
}
