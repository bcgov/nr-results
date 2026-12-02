package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.admin.districtoptions.Dist515Context;
import ca.bc.gov.nrs.results.api.admin.districtoptions.Dist515Options;
import ca.bc.gov.nrs.results.api.admin.districtoptions.Dist515SaveRequest;
import ca.bc.gov.nrs.results.api.admin.districtoptions.Dist515Service;
import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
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
 * RESULTS515 District Options (legacy {@code /results515DistrictOptionsAction}, docs/legacy/screens.md AD515):
 * RESULTS_APPROVAL and RESULTS_SYSTEM_ADMIN.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "District options", description = "RESULTS515: autogenerate opening numbers, district inbox e-mail")
public class Dist515Controller {

  private final Dist515Service service;
  private final UserContextService users;

  public Dist515Controller(Dist515Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  private static boolean systemAdmin() {
    return RequestUtil.getCanonicalRoles().contains(ResultsRoles.SYSTEM_ADMIN);
  }

  @GetMapping("/admin/district-options/context")
  @PreAuthorize("@webade.can('RESULTS515DISTRICTOPTIONSACTION')")
  @Operation(summary = "RESULTS515 entry: District drop-down, whether it is enabled, default district")
  public Dist515Context context() {
    return service.context(users.current(), systemAdmin());
  }

  @GetMapping("/admin/district-options")
  @PreAuthorize("@webade.can('RESULTS515DISTRICTOPTIONSACTION/Go')")
  @Operation(summary = "RESULTS515 Go: the options of a district")
  public Dist515Options get(@RequestParam(required = false) Long orgUnitNo) {
    return service.get(orgUnitNo, users.current(), systemAdmin());
  }

  @PostMapping("/admin/district-options")
  @PreAuthorize("@webade.can('RESULTS515DISTRICTOPTIONSACTION/Save')")
  @Operation(summary = "RESULTS515 Save: add or change the district's profile")
  public Dist515Options save(@RequestBody Dist515SaveRequest request) {
    return service.save(request, users.current(), systemAdmin());
  }
}
