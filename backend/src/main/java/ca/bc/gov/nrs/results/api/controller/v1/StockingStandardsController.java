package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ActionRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ActionResult;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ChangeMode;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Layer;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Screen;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS310 Stocking Standards (legacy {@code /results310StockingStdsAction}). The screen is
 * read-only; its buttons lead to RESULTS311 (four "No Approval Required" modes), RESULTS312
 * (Amendment) and Submit Amendment. Each endpoint is gated by the WebADE action legacy checked
 * for the submitted button label ({@code RESULTS310STOCKINGSTDSACTION/<label>}).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening stocking standards", description = "RESULTS310 Stocking Standards")
public class StockingStandardsController {

  private final Ssu310Service service;
  private final UserContextService users;

  public StockingStandardsController(Ssu310Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/stocking-standards")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION')")
  @Operation(summary = "The opening's standards units (RESULTS_310_STOCKING_STDS GET, after the tombstone view check)")
  public Ssu310Screen get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }

  @GetMapping("/openings/{openingId}/stocking-standards/units/{stockingStandardUnitId}/layers")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION')")
  @Operation(summary = "Layer grid of one standards unit (RESULTS_310_SUB_LAYER)")
  public List<Ssu310Layer> layers(@PathVariable long openingId, @PathVariable long stockingStandardUnitId) {
    return service.layers(openingId, stockingStandardUnitId, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-standards/approved-variation")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION/Approved Variation')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Approved Variation: the opening must be APP to open RESULTS311 (VAR)")
  public void approvedVariation(@PathVariable long openingId) {
    service.checkChangeMode(openingId, Ssu310ChangeMode.VARIATION, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-standards/site-plan-amendment")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION/Site Plan Amendment')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Site Plan Amendment: the opening must be APP to open RESULTS311 (SPA)")
  public void sitePlanAmendment(@PathVariable long openingId) {
    service.checkChangeMode(openingId, Ssu310ChangeMode.SITE_PLAN, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-standards/correction")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION/Correction')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Correction: the opening must be APP to open RESULTS311 (COR)")
  public void correction(@PathVariable long openingId) {
    service.checkChangeMode(openingId, Ssu310ChangeMode.CORRECTION, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-standards/minor-amendment")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION/Minor Amendment')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Minor Amendment: the opening must be APP to open RESULTS311 (MIN)")
  public void minorAmendment(@PathVariable long openingId) {
    service.checkChangeMode(openingId, Ssu310ChangeMode.MINOR, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-standards/amendment")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION/Major Amendment')")
  @Operation(summary = "Amendment: create the amendment of an APP opening (RESULTS_OPENING.CREATE_AMENDMENT), then RESULTS312")
  public Ssu310ActionResult amendment(@PathVariable long openingId, @RequestBody Ssu310ActionRequest request) {
    return service.createAmendment(openingId, request, users.current());
  }

  @PostMapping("/openings/{openingId}/stocking-standards/submit-amendment")
  @PreAuthorize("@webade.can('RESULTS310STOCKINGSTDSACTION/Submit Amendment')")
  @Operation(summary = "Submit Amendment: the AMD opening goes to SUB (RESULTS_201_INBOX_SRCH SUBMIT)")
  public Ssu310ActionResult submitAmendment(@PathVariable long openingId, @RequestBody Ssu310ActionRequest request) {
    return service.submitAmendment(openingId, request, users.current());
  }
}
