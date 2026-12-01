package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Requests;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Service;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Views;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Set;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS317 Maintain Activity Detail (legacy {@code /results317MntActRsltsAction}). Entry needs the screen action;
 * Save and Delete their button actions ({@code RESULTS317MNTACTRSLTSACTION/Save}, {@code /Delete}), as WebADE did.
 * The service then applies the write template and the 317 button rule (docs/opening-writes.md §3).
 */
@RestController
@RequestMapping(URL.BASE_URL + "/openings/{openingId}/activity-details")
@Tag(name = "Opening activity detail", description = "RESULTS317: planned and completed silviculture activities")
public class MaintainActivityController {

  private static final String A = Act317Service.SCREEN;

  private final Act317Service service;
  private final UserContextService users;

  public MaintainActivityController(Act317Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/new")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "A blank activity (315 Add Activity) with the user's button and field flags")
  public Act317Views.Screen blank(@PathVariable long openingId) {
    return service.blank(openingId, caller());
  }

  @GetMapping("/{atuId}")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "An activity (RESULTS_317_MNT_ACT_RSLTS.GET) with its planting stock")
  public Act317Views.Screen screen(@PathVariable long openingId, @PathVariable long atuId) {
    return service.screen(openingId, atuId, caller());
  }

  @PostMapping
  @PreAuthorize("@webade.can('" + A + "/Save')")
  @Operation(summary = "Save a new activity (RESULTS_317_MNT_ACT_RSLTS.SAVE add)")
  public Act317Views.Screen add(@PathVariable long openingId, @RequestBody Act317Requests.Save req) {
    return service.save(openingId, null, req, caller());
  }

  @PutMapping("/{atuId}")
  @PreAuthorize("@webade.can('" + A + "/Save')")
  @Operation(summary = "Save an activity and its planting stock (RESULTS_317_MNT_ACT_RSLTS.SAVE change)")
  public Act317Views.Screen save(@PathVariable long openingId, @PathVariable long atuId,
      @RequestBody Act317Requests.Save req) {
    return service.save(openingId, atuId, req, caller());
  }

  @DeleteMapping("/{atuId}")
  @PreAuthorize("@webade.can('" + A + "/Delete')")
  @Operation(summary = "Delete an activity (RESULTS_317_MNT_ACT_RSLTS.REMOVE)")
  public Act317Views.Deleted delete(@PathVariable long openingId, @PathVariable long atuId,
      @RequestBody Act317Requests.Delete req) {
    return service.delete(openingId, atuId, req, caller());
  }

  private Act317Service.Caller caller() {
    Set<String> roles = RequestUtil.getCanonicalRoles();
    return new Act317Service.Caller(users.current(), roles.contains(ResultsRoles.SYSTEM_ADMIN),
        roles.contains(ResultsRoles.PROJECT_UPDATE));
  }
}
