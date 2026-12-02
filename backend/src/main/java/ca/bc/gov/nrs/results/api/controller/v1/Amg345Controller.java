package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Service;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Candidate;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Opening;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SelectionRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitResult;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneSearchRequest;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS345 Opening Amalgamation request ({@code Results345OpenAmalgAction}; docs/legacy/screens.md "RESULTS345").
 * Each endpoint is gated by its legacy button action ({@code RESULTS345OPENAMALGACTION/<label>},
 * webade-action-grants.csv). Remove, Clear, Back, History, SP Map and the client / tenure lookups are UI only.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/amalgamation-requests")
@Tag(name = "Opening amalgamation request", description = "RESULTS345: submit openings for amalgamation")
public class Amg345Controller {

  private final Amg345Service service;
  private final UserContextService users;

  public Amg345Controller(Amg345Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @PostMapping("/tombstone-search")
  @PreAuthorize("@webade.can('RESULTS345OPENAMALGACTION/Go')")
  @Operation(summary = "Go: the opening for the criteria, with its amalgamation row (legacy GET)")
  public Candidate search(@RequestBody TombstoneSearchRequest request) {
    return service.search(request, users.current());
  }

  @GetMapping("/openings/{openingId}")
  @PreAuthorize("@webade.can('RESULTS345OPENAMALGACTION')")
  @Operation(summary = "The opening and its amalgamation row (legacy GET on entry with an opening)")
  public Candidate get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }

  @PostMapping("/select-primary")
  @PreAuthorize("@webade.can('RESULTS345OPENAMALGACTION/Select as Primary')")
  @Operation(summary = "Select as Primary: checks the opening (APP, district, duplicates) and returns its row")
  public Opening selectPrimary(@RequestBody SelectionRequest request) {
    return service.select(request, true, users.current());
  }

  @PostMapping("/add-to-list")
  @PreAuthorize("@webade.can('RESULTS345OPENAMALGACTION/Add to Amalgamation List')")
  @Operation(summary = "Add to Amalgamation List: checks the opening (APP, district, duplicates) and returns its row")
  public Opening addToList(@RequestBody SelectionRequest request) {
    return service.select(request, false, users.current());
  }

  @PostMapping
  @PreAuthorize("@webade.can('RESULTS345OPENAMALGACTION/Submit Amalgamation')")
  @Operation(summary = "Submit Amalgamation: creates the AMG opening and the request (legacy SAVE) and e-mails it")
  public SubmitResult submit(@RequestBody SubmitRequest request) {
    return service.submit(request, users.current());
  }
}
