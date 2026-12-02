package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Service;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.SaveRequest;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.View;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS341 Annual Silviculture Accomplishments ({@code Results341AnnualSilvAccompAction}; docs/legacy/screens.md
 * "RESULTS341"). Each endpoint is gated by its legacy button action ({@code RESULTS341ANNUALSILVACCOMPACTION/<label>},
 * webade-action-grants.csv). Cancel and the searchFile / searchMethod lookups are UI only.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/annual-silviculture")
@Tag(name = "Annual silviculture accomplishments", description = "RESULTS341: licence-level accomplishments")
public class Annual341Controller {

  private final Annual341Service service;
  private final UserContextService users;

  public Annual341Controller(Annual341Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping
  @PreAuthorize("@webade.can('RESULTS341ANNUALSILVACCOMPACTION/Go')")
  @Operation(summary = "Go: the licence's accomplishments for a district and fiscal year (legacy GET)")
  public View get(@RequestParam(required = false) String orgUnitNo,
      @RequestParam(required = false) String forestFileId, @RequestParam(required = false) String fiscalYear) {
    return service.get(orgUnitNo, forestFileId, fiscalYear, users.current());
  }

  @PostMapping("/accomplishments")
  @PreAuthorize("@webade.can('RESULTS341ANNUALSILVACCOMPACTION/Save')")
  @Operation(summary = "Save a new accomplishment (legacy SAVE, insert)")
  public View create(@RequestBody SaveRequest request) {
    return service.save(null, request, users.current());
  }

  @PutMapping("/accomplishments/{id}")
  @PreAuthorize("@webade.can('RESULTS341ANNUALSILVACCOMPACTION/Save')"
      + " and @webade.can('RESULTS341ANNUALSILVACCOMPACTION/Update')")
  @Operation(summary = "Save an accomplishment loaded with Update (legacy SAVE, revision-checked update)")
  public View update(@PathVariable long id, @RequestBody SaveRequest request) {
    return service.save(id, request, users.current());
  }

  @DeleteMapping("/accomplishments/{id}")
  @PreAuthorize("@webade.can('RESULTS341ANNUALSILVACCOMPACTION/Delete')")
  @Operation(summary = "Delete an accomplishment (legacy REMOVE)")
  public View delete(@PathVariable long id, @RequestParam long revisionCount) {
    return service.delete(id, revisionCount, users.current());
  }
}
