package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.admin.activitycodes.Act510List;
import ca.bc.gov.nrs.results.api.admin.activitycodes.Act510SaveRequest;
import ca.bc.gov.nrs.results.api.admin.activitycodes.Act510Service;
import ca.bc.gov.nrs.results.api.constants.v1.URL;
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
 * RESULTS510 Activity Maintenance (legacy {@code /results510ActivityMaintAction}, docs/legacy/screens.md AD510).
 * Every RESULTS510 action is granted to RESULTS_SYSTEM_ADMIN only. Update / Cancel and the VCR buttons only moved
 * data on screen (UI only).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Activity codes", description = "RESULTS510: base/technique/method cross-reference maintenance")
public class Act510Controller {

  private final Act510Service service;
  private final UserContextService users;

  public Act510Controller(Act510Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/admin/activity-codes")
  @PreAuthorize("@webade.can('RESULTS510ACTIVITYMAINTACTION/Go')")
  @Operation(summary = "RESULTS510 Go: the xrefs of a base (and technique)")
  public Act510List list(@RequestParam(required = false) String baseCode,
      @RequestParam(required = false) String techniqueCode) {
    return service.list(baseCode, techniqueCode);
  }

  @PostMapping("/admin/activity-codes")
  @PreAuthorize("@webade.can('RESULTS510ACTIVITYMAINTACTION/Save')")
  @Operation(summary = "RESULTS510 Save: add an xref, or change the unit cost of the one loaded by Update")
  public Act510List save(@RequestBody Act510SaveRequest request) {
    return service.save(request, users.current());
  }
}
