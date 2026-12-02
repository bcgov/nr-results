package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.add.AddOpeningRequest;
import ca.bc.gov.nrs.results.api.opening.add.AddOpeningResult;
import ca.bc.gov.nrs.results.api.opening.add.AddOpeningService;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** RESULTS302 Add New Opening (legacy entry: the "Add" button of RESULTS301). */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Add opening", description = "RESULTS302 Add New Opening")
public class AddOpeningController {

  private final AddOpeningService service;
  private final UserContextService users;

  public AddOpeningController(AddOpeningService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @PostMapping("/openings")
  @PreAuthorize("@webade.can('RESULTS302ADDOPENINGACTION/Save')")
  @Operation(summary = "Create an opening (RESULTS_302_ADD_OPENING SAVE)")
  public AddOpeningResult save(@RequestBody AddOpeningRequest request) {
    return service.save(request, users.current());
  }
}
