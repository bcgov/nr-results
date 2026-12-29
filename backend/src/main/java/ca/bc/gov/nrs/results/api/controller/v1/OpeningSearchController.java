package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.opening.OpeningSearchDefaults;
import ca.bc.gov.nrs.results.api.search.opening.OpeningSearchRequest;
import ca.bc.gov.nrs.results.api.search.opening.OpeningSearchResponse;
import ca.bc.gov.nrs.results.api.search.opening.OpeningSearchService;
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

/** SIL56 Opening Tenure Search. Legacy WebADE action RESULTS56OPENTENSRCHACTION. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening search", description = "SIL56 Opening Tenure Search")
public class OpeningSearchController {

  private final OpeningSearchService service;
  private final UserContextService users;

  public OpeningSearchController(OpeningSearchService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping(URL.OPENING_SEARCH_DEFAULTS)
  @PreAuthorize("@webade.can('RESULTS56OPENTENSRCHACTION')")
  @Operation(summary = "Criteria defaults for the current user (fresh screen / Clear)")
  public OpeningSearchDefaults defaults() {
    return service.defaults(users.current());
  }

  @PostMapping(URL.OPENING_SEARCH)
  @PreAuthorize("@webade.can('RESULTS56OPENTENSRCHACTION')")
  @Operation(summary = "Search openings; defaults to 50 rows per page (1..100 supported)")
  public OpeningSearchResponse search(@RequestBody OpeningSearchRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size) {
    return service.search(request, page, size, users.current());
  }
}
