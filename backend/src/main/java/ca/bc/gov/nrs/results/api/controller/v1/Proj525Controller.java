package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.projects.Proj525Requests;
import ca.bc.gov.nrs.results.api.projects.Proj525Service;
import ca.bc.gov.nrs.results.api.projects.Proj525Views;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Set;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS525 Maintain Project (legacy {@code /results525MaintainProjectAction}). Each endpoint needs the legacy
 * button action and, for calls into {@code RESULTS_525_MAINTAIN_PROJECTS}, that procedure's WebADE DB action; the
 * service then applies {@code getUserPermission} and the button state rules.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/projects")
@Tag(name = "Maintain project", description = "RESULTS525 Maintain Project")
public class Proj525Controller {

  static final String A = "RESULTS525MAINTAINPROJECTACTION";
  static final String DB = "RESULTS_525_MAINTAIN_PROJECTS";

  private final Proj525Service service;
  private final UserContextService users;

  public Proj525Controller(Proj525Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/new")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "RESULTS525 entry / Add New: a blank project form with the user's permission")
  public Proj525Views.Screen blank() {
    return service.blank(caller());
  }

  @GetMapping("/lookup")
  @PreAuthorize("@webade.can('" + A + "/Go') and @webade.can('" + DB + ".GET')")
  @Operation(summary = "RESULTS525 Go: a project by its Project ID (e.g. PL2004DCR0001)")
  public Proj525Views.Screen lookup(@RequestParam(defaultValue = "") String projectId) {
    return service.lookup(projectId, caller());
  }

  @GetMapping("/{projectId:\\d+}")
  @PreAuthorize("@webade.can('" + A + "') and @webade.can('" + DB + ".GET')")
  @Operation(summary = "RESULTS525 (520/521 Details): a project, its units and figures")
  public Proj525Views.Screen get(@PathVariable long projectId) {
    return service.get(projectId, caller());
  }

  @PostMapping
  @PreAuthorize("@webade.can('" + A + "/Save') and @webade.can('" + DB + ".SAVE')")
  @Operation(summary = "RESULTS525 Save of a new project (SAVE add)")
  public Proj525Views.Screen add(@RequestBody Proj525Requests.Save request) {
    return service.save(null, request, caller());
  }

  @PutMapping("/{projectId:\\d+}")
  @PreAuthorize("@webade.can('" + A + "/Save') and @webade.can('" + DB + ".SAVE')")
  @Operation(summary = "RESULTS525 Save of a project (SAVE change, optimistic lock on revisionCount)")
  public Proj525Views.Screen save(@PathVariable long projectId, @RequestBody Proj525Requests.Save request) {
    return service.save(projectId, request, caller());
  }

  @PostMapping("/{projectId:\\d+}/delete")
  @PreAuthorize("@webade.can('" + A + "/Delete') and @webade.can('" + DB + ".REMOVE')")
  @Operation(summary = "RESULTS525 Delete (REMOVE)")
  public Proj525Views.Screen delete(@PathVariable long projectId, @RequestBody Proj525Requests.Delete request) {
    return service.delete(projectId, request, caller());
  }

  @PutMapping("/{projectId:\\d+}/units/{atuId}")
  @PreAuthorize("@webade.can('" + A + "/Save Update') and @webade.can('" + DB + ".SAVE_ITEM')")
  @Operation(summary = "RESULTS525 Project Units Save (SAVE_ITEM: the unit bid price)")
  public Proj525Views.Screen saveUnit(@PathVariable long projectId, @PathVariable long atuId,
      @RequestBody Proj525Requests.SaveUnit request) {
    return service.saveUnit(projectId, atuId, request, caller());
  }

  @PostMapping("/{projectId:\\d+}/units/{atuId}/remove")
  @PreAuthorize("@webade.can('" + A + "/Remove') and @webade.can('" + DB + ".REMOVE_ITEM')")
  @Operation(summary = "RESULTS525 Project Units Remove (REMOVE_ITEM: the activity leaves the project)")
  public Proj525Views.Screen removeUnit(@PathVariable long projectId, @PathVariable long atuId,
      @RequestBody Proj525Requests.RemoveUnit request) {
    return service.removeUnit(projectId, atuId, request, caller());
  }

  @PostMapping("/{projectId:\\d+}/units")
  @PreAuthorize("@webade.can('" + A + "/Add Activity')"
      + " and @webade.can('RESULTS105ACTIVITYSEARCHACTION/Select')")
  @Operation(summary = "RESULTS525 Add Activity via RESULTS105 Select (ASSIGN_ACTIVITIES; R25 revision check)")
  public Proj525Views.Screen assign(@PathVariable long projectId, @RequestBody Proj525Requests.Assign request) {
    return service.assign(projectId, request, caller());
  }

  private Proj525Service.Caller caller() {
    Set<String> roles = RequestUtil.getCanonicalRoles();
    return new Proj525Service.Caller(users.current(), roles.contains(ResultsRoles.SYSTEM_ADMIN),
        roles.contains(ResultsRoles.PROJECT_VIEW));
  }
}
