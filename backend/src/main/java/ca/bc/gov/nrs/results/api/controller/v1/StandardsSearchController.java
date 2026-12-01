package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchDefaults;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchRequest;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchResponse;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchService;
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
 * RESULTS501 Standards Search (Search &gt; Code Table Search, Admin &gt; Standards
 * Admin, Event Tracking &gt; Standards Search, and the searchStandards lookup).
 * Legacy WebADE action RESULTS501STDSSRCHACTION.
 */
@RestController
@RequestMapping("/api/v1/results")
@Tag(name = "Standards search", description = "RESULTS501 Standards Search")
public class StandardsSearchController {

  private final StandardsSearchService service;
  private final UserContextService users;

  public StandardsSearchController(StandardsSearchService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/standards-search/defaults")
  @PreAuthorize("@webade.can('RESULTS501STDSSRCHACTION')")
  @Operation(summary = "Criteria defaults for the current user (fresh screen / Clear)")
  public StandardsSearchDefaults defaults() {
    return service.defaults(users.current());
  }

  @PostMapping("/standards-search")
  @PreAuthorize("@webade.can('RESULTS501STDSSRCHACTION')")
  @Operation(summary = "Search standards regimes; 50 rows per page as legacy")
  public StandardsSearchResponse search(@RequestBody StandardsSearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page);
  }
}
