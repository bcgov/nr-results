package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316DeleteRequest;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316SaveRequest;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Screen;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS316 Disturbance Results (legacy {@code /results316DisturbRsltsAction}): one disturbance (base DN) activity
 * of an opening. Gated by the legacy screen action (reads) and the Save / Delete button actions (writes).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening disturbances", description = "RESULTS316: disturbance results of an opening")
public class DisturbanceController {

  private final Dist316Service service;
  private final UserContextService users;

  public DisturbanceController(Dist316Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/disturbances/new")
  @PreAuthorize("@webade.can('RESULTS316DISTURBRSLTSACTION')")
  @Operation(summary = "A blank disturbance with the prime licence defaults (GET_DEFAULTS)")
  public Dist316Screen newDisturbance(@PathVariable long openingId) {
    return service.newDisturbance(openingId, users.current());
  }

  @GetMapping("/openings/{openingId}/disturbances/{atuId}")
  @PreAuthorize("@webade.can('RESULTS316DISTURBRSLTSACTION')")
  @Operation(summary = "One disturbance (RESULTS_316_DISTURB_RSLTS GET)")
  public Dist316Screen get(@PathVariable long openingId, @PathVariable long atuId) {
    return service.get(openingId, atuId, users.current());
  }

  @PostMapping("/openings/{openingId}/disturbances")
  @PreAuthorize("@webade.can('RESULTS316DISTURBRSLTSACTION/Save')")
  @Operation(summary = "Save a new disturbance (SAVE / ADD)")
  public Dist316Screen add(@PathVariable long openingId, @RequestBody Dist316SaveRequest request) {
    return service.save(openingId, null, request, users.current());
  }

  @PutMapping("/openings/{openingId}/disturbances/{atuId}")
  @PreAuthorize("@webade.can('RESULTS316DISTURBRSLTSACTION/Save')")
  @Operation(summary = "Save a disturbance (SAVE / CHANGE)")
  public Dist316Screen change(@PathVariable long openingId, @PathVariable long atuId,
      @RequestBody Dist316SaveRequest request) {
    return service.save(openingId, atuId, request, users.current());
  }

  @DeleteMapping("/openings/{openingId}/disturbances/{atuId}")
  @PreAuthorize("@webade.can('RESULTS316DISTURBRSLTSACTION/Delete')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete a disturbance (REMOVE)")
  public void delete(@PathVariable long openingId, @PathVariable long atuId,
      @RequestBody Dist316DeleteRequest request) {
    service.remove(openingId, atuId, request, users.current());
  }
}
