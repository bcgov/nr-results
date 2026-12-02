package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.standards.Std206Service;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** RESULTS206 Standards popup (legacy {@code /results206StandardsAction?openingId=}). */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening standards list", description = "RESULTS206: SUs of an opening and their standards ids")
public class Std206Controller {

  private final Std206Service service;
  private final UserContextService users;

  public Std206Controller(Std206Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/standards-units/regimes")
  @PreAuthorize("@webade.can('RESULTS206STANDARDSACTION')")
  @Operation(summary = "RESULTS206: the opening's SUs and their standards regime ids")
  public Std206Service.Std206List list(@PathVariable long openingId) {
    return service.list(openingId, users.current());
  }
}
