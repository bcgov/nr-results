package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.activity.ActivitySearchDefaults;
import ca.bc.gov.nrs.results.api.search.activity.ActivitySearchRequest;
import ca.bc.gov.nrs.results.api.search.activity.ActivitySearchResponse;
import ca.bc.gov.nrs.results.api.search.activity.ActivitySearchService;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS105 Activity Search (menu screen, and the "Activity Search and
 * Select" mode used by RESULTS525). Legacy WebADE action RESULTS105ACTIVITYSEARCHACTION.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Activity search", description = "RESULTS105 Activity Search")
public class ActivitySearchController {

  private final ActivitySearchService service;
  private final UserContextService users;

  public ActivitySearchController(ActivitySearchService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/activity-search/defaults")
  @PreAuthorize("@webade.can('RESULTS105ACTIVITYSEARCHACTION')")
  @Operation(summary = "Normal-mode criteria defaults for the current user (fresh screen / Clear)")
  public ActivitySearchDefaults defaults() {
    return service.defaults(users.current());
  }

  @PostMapping("/activity-search")
  @PreAuthorize("@webade.can('RESULTS105ACTIVITYSEARCHACTION')")
  @Operation(summary = "Search activities (ATUs); 50 rows per page as legacy")
  public ActivitySearchResponse search(@RequestBody ActivitySearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page, users.current());
  }
}
