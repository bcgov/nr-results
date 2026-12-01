package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Service;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS328 Forest Cover Edit (legacy {@code /results321OpenForestCovEditAction}). The screen is gated by the
 * legacy entry action, Save by its button action. The structural edits (Add / Delete Polygon, NMA, Layer, Species,
 * Damage, the layer toggle) were server round trips on session state; they are client-side now and their outcome
 * is posted with Save.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/openings/{openingId}/forest-cover/edit")
@Tag(name = "Opening forest cover edit", description = "RESULTS328: edit a forest cover, or create a new one")
public class Fc328Controller {

  private static final String A = "RESULTS321OPENFORESTCOVEDITACTION";

  private final Fc328Service service;
  private final UserContextService users;

  public Fc328Controller(Fc328Service service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "The current forest cover for edit (321 Edit), positioned on forestCoverId")
  public Fc328Views.Screen edit(@PathVariable long openingId,
      @RequestParam(required = false) Long forestCoverId) {
    return service.load(openingId, forestCoverId, users.current());
  }

  @GetMapping("/new")
  @PreAuthorize("@webade.can('" + A + "')")
  @Operation(summary = "A new forest cover (320 New Forest Cover): one blank polygon")
  public Fc328Views.Screen newForestCover(@PathVariable long openingId) {
    return service.loadNew(openingId, users.current());
  }

  @PutMapping
  @PreAuthorize("@webade.can('" + A + "/Save')")
  @Operation(summary = "Save Forest Cover: the whole forest cover (every polygon)")
  public Fc328Views.SaveResult save(@PathVariable long openingId, @RequestBody Fc328Views.SaveRequest req) {
    return service.save(openingId, req, users.current());
  }
}
