package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.stdunit.StandardsUnitSearchDefaults;
import ca.bc.gov.nrs.results.api.search.stdunit.StandardsUnitSearchRequest;
import ca.bc.gov.nrs.results.api.search.stdunit.StandardsUnitSearchResponse;
import ca.bc.gov.nrs.results.api.search.stdunit.StandardsUnitSearchService;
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

/** RESULTS110 Standards Unit Search. Legacy WebADE action RESULTS110STDUNITSRCHACTION. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Standards unit search", description = "RESULTS110 Standards Unit Search")
public class StandardsUnitSearchController {

  private final StandardsUnitSearchService service;
  private final UserContextService users;

  public StandardsUnitSearchController(StandardsUnitSearchService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/standards-unit-search/defaults")
  @PreAuthorize("@webade.can('RESULTS110STDUNITSRCHACTION')")
  @Operation(summary = "Criteria defaults for the current user (fresh screen / Clear)")
  public StandardsUnitSearchDefaults defaults() {
    return service.defaults(users.current());
  }

  @PostMapping("/standards-unit-search")
  @PreAuthorize("@webade.can('RESULTS110STDUNITSRCHACTION')")
  @Operation(summary = "Search standards units (one row per stocking layer); 50 rows per page")
  public StandardsUnitSearchResponse search(@RequestBody StandardsUnitSearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page, users.current());
  }
}
