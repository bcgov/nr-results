package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.tenure.MultiTenure;
import ca.bc.gov.nrs.results.api.opening.tenure.MultiTenureService;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureSaveRequest;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS305 Multi-Tenure (legacy {@code /results305MultiTenureAction}): the
 * tenures (CUT_BLOCK_OPEN_ADMIN rows) of an opening, add a tenure, change the
 * prime licence, delete. Each endpoint is gated by the legacy WebADE action
 * of its button. Update (load a row into the edit area) and Cancel (clear it)
 * never reached the server in a way that changed data, so they are UI only
 * (gated there by {@code RESULTS305MULTITENUREACTION/Update} and {@code /Cancel}).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening multi-tenure", description = "RESULTS305: tenures linked to an opening")
public class MultiTenureController {

  private final MultiTenureService service;
  private final UserContextService users;

  public MultiTenureController(MultiTenureService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/tenures")
  @PreAuthorize("@webade.can('RESULTS305MULTITENUREACTION')")
  @Operation(summary = "Tenures of an opening (RESULTS_305_MULTI_TENURE GET, after the tombstone view check)")
  public MultiTenure get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }

  @PostMapping("/openings/{openingId}/tenures")
  @PreAuthorize("@webade.can('RESULTS305MULTITENUREACTION/Save')")
  @Operation(summary = "Save: add a tenure (no revision count) or change the prime licence of a listed tenure")
  public MultiTenure save(@PathVariable long openingId, @RequestBody TenureSaveRequest request) {
    return service.save(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/tenures/{cutBlockOpenAdminId}/delete")
  @PreAuthorize("@webade.can('RESULTS305MULTITENUREACTION/Delete')")
  @Operation(summary = "Delete a tenure (released to FTA, or physically deleted for a partial last tenure)")
  public MultiTenure delete(@PathVariable long openingId, @PathVariable long cutBlockOpenAdminId,
      @RequestBody TenureDeleteRequest request) {
    return service.remove(openingId, cutBlockOpenAdminId, request, users.current());
  }
}
