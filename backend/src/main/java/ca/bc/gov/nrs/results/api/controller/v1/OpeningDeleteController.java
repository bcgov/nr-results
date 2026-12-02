package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteRules;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteService;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RESULTS301 Opening Inquiry "Delete" (legacy {@code Results301OpeningInquiryAction.handleDelete}). */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening delete", description = "RESULTS301 Delete: removes an opening and its data")
public class OpeningDeleteController {

  private final OpeningDeleteService service;
  private final UserContextService users;

  public OpeningDeleteController(OpeningDeleteService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @DeleteMapping("/openings/{openingId}")
  @PreAuthorize("@webade.can('RESULTS301OPENINGINQUIRYACTION/Delete')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete an opening (legacy RESULTS_301_OPENING_INQUIRY REMOVE + RESULTS_DELETE_OPENING); "
      + "204 = legacy \"Delete successful.\"")
  public void delete(@PathVariable long openingId, @RequestBody(required = false) OpeningDeleteRequest request) {
    Set<String> roles = RequestUtil.getCanonicalRoles();
    service.delete(openingId, request, new OpeningDeleteRules.Caller(users.current(),
        roles.contains(ResultsRoles.SYSTEM_ADMIN), roles.contains(ResultsRoles.APPROVAL)));
  }
}
