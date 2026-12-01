package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315DeleteRequest;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315List;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315Service;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315Sort;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315Summary;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS315 Activities (legacy {@code /results315ActivitiesAction}): the activity treatment units of an opening,
 * the row Delete, and the lookup the frontend resolver of {@code /openings/:id/activities/:atuId} uses. Each
 * endpoint is gated by the legacy WebADE action of its button. Details / Add Activity / Add Disturbance / Copy
 * Regime only navigated, so they are UI only (gated there).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening activities", description = "RESULTS315: activities of an opening")
public class ActivitiesController {

  private final Act315Service service;
  private final UserContextService users;

  public ActivitiesController(Act315Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/activities")
  @PreAuthorize("@webade.can('RESULTS315ACTIVITIESACTION')")
  @Operation(summary = "Activities of an opening (RESULTS_315_ACTIVITIES GET / Sort)")
  public Act315List list(@PathVariable long openingId, @RequestParam(required = false) String sort) {
    return service.list(openingId, Act315Sort.of(sort), users.current());
  }

  @GetMapping("/openings/{openingId}/activities/{atuId}/summary")
  @PreAuthorize("@webade.can('RESULTS315ACTIVITIESACTION')")
  @Operation(summary = "Base and results indicator of one activity (picks RESULTS316 or RESULTS317)")
  public Act315Summary summary(@PathVariable long openingId, @PathVariable long atuId) {
    return service.summary(openingId, atuId, users.current());
  }

  @DeleteMapping("/openings/{openingId}/activities/{atuId}")
  @PreAuthorize("@webade.can('RESULTS315ACTIVITIESACTION/Delete')")
  @Operation(summary = "Row Delete (RESULTS_315_ACTIVITIES REMOVE); returns the re-read list")
  public Act315List delete(@PathVariable long openingId, @PathVariable long atuId,
      @RequestBody Act315DeleteRequest request) {
    return service.remove(openingId, atuId, request, users.current());
  }
}
