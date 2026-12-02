package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverDeleteService;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS320 "Delete Forest Cover" (legacy {@code Results320ForestCovSummAction} action {@code fcDelete}). The
 * button had no WebADE grant of its own ({@code RESULTS320FORESTCOVSUMMACTION/fcDelete} is in no role): it was
 * enabled for System Admin only, so the endpoint takes the screen's entry action and the service requires
 * {@code RESULTS_SYSTEM_ADMIN} (403 otherwise).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening forest cover", description = "RESULTS320: delete all forest cover of an opening")
public class ForestCoverDeleteController {

  private final ForestCoverDeleteService service;
  private final UserContextService users;

  public ForestCoverDeleteController(ForestCoverDeleteService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @DeleteMapping("/openings/{openingId}/forest-cover")
  @PreAuthorize("@webade.can('RESULTS320FORESTCOVSUMMACTION')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete all forest cover of an opening (RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER); "
      + "204 = legacy \"Delete successful.\"")
  public void delete(@PathVariable long openingId, @RequestBody(required = false) ForestCoverDeleteRequest request) {
    service.delete(openingId, request, users.current(),
        RequestUtil.getCanonicalRoles().contains(ResultsRoles.SYSTEM_ADMIN));
  }
}
