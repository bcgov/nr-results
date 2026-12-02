package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.milestone.screen.Ms325Service;
import ca.bc.gov.nrs.results.api.opening.milestone.screen.Ms325Views;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS325 Milestones ({@code /results325MilestonesAction}) and RESULTS326 Authorization Confirmation
 * ({@code /results326AuthorizationConfirmAction}). Gates are the legacy WebADE actions: the screen entry for the
 * GET, the row Update button plus RESULTS326 Authorized for the confirmation, Save and Undeclare for the writes.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening milestones", description = "RESULTS325 milestones and declarations, RESULTS326 confirmation")
public class Ms325Controller {

  private final Ms325Service service;
  private final UserContextService users;

  public Ms325Controller(Ms325Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/milestones")
  @PreAuthorize("@webade.can('" + Ms325Service.SCREEN + "')")
  @Operation(summary = "Milestones grid, comments and button states (RESULTS_325_MILESTONES GET)")
  public Ms325Views.Screen get(@PathVariable long openingId) {
    return service.get(openingId, caller());
  }

  @PostMapping("/openings/{openingId}/milestones/authorization")
  @PreAuthorize("@webade.can('" + Ms325Service.UPDATE + "') and @webade.can('" + Ms325Service.AUTHORIZED + "')")
  @Operation(summary = "RESULTS326 Authorized: the authorization token (opening, licence, user) for this session")
  public Ms325Views.Authorization authorize(@PathVariable long openingId) {
    return service.authorize(openingId, caller());
  }

  @PutMapping("/openings/{openingId}/milestones")
  @PreAuthorize("@webade.can('" + Ms325Service.SAVE + "')")
  @Operation(summary = "Declare (Save) a milestone with its comments (RESULTS_325_MILESTONES SAVE_ITEM)")
  public Ms325Views.Screen declare(@PathVariable long openingId, @RequestBody Ms325Views.DeclareRequest request) {
    return service.declare(openingId, request, caller());
  }

  @PostMapping("/openings/{openingId}/milestones/undeclare")
  @PreAuthorize("@webade.can('" + Ms325Service.UNDECLARE + "')")
  @Operation(summary = "Undeclare a milestone with a reason (RESULTS_325_MILESTONES undeclare)")
  public Ms325Views.Screen undeclare(@PathVariable long openingId,
      @RequestBody Ms325Views.UndeclareRequest request) {
    return service.undeclare(openingId, request, caller());
  }

  private Ms325Service.Caller caller() {
    return new Ms325Service.Caller(users.current(), RequestUtil.getCanonicalRoles());
  }
}
