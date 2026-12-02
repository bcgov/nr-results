package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneSearchRequest;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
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
 * The opening tombstone (header of every opening tab, legacy
 * {@code tombstone.jsp} + {@code RESULTS_TOMBSTONE.GET}).
 *
 * <p>Gate: the tombstone belongs to no single screen. Legacy ran it inside
 * whichever opening tab was entered, checked by that tab's WebADE entry
 * action, so the endpoints accept the entry action of any of the nine opening
 * tabs ({@link #ANY_OPENING_TAB}). Checking only RESULTS301 would lock out the
 * project roles, which may enter only the Projects tab (RESULTS521).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening tombstone", description = "Opening header shared by the opening tabs")
public class OpeningTombstoneController {

  /** Entry action of any opening tab (C3 tab bar). */
  public static final String ANY_OPENING_TAB =
      "@webade.can('RESULTS301OPENINGINQUIRYACTION') or @webade.can('RESULTS305MULTITENUREACTION')"
          + " or @webade.can('RESULTS310STOCKINGSTDSACTION') or @webade.can('RESULTS315ACTIVITIESACTION')"
          + " or @webade.can('RESULTS521OPENINGPROJECTSACTION') or @webade.can('RESULTS320FORESTCOVSUMMACTION')"
          + " or @webade.can('RESULTS325MILESTONESACTION') or @webade.can('RESULTS330LANDSTATUSACTION')"
          + " or @webade.can('RESULTS401ATTACHMENTSACTION')";

  private final TombstoneService service;
  private final UserContextService users;

  public OpeningTombstoneController(TombstoneService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/tombstone")
  @PreAuthorize(ANY_OPENING_TAB)
  @Operation(summary = "Tombstone of an opening (legacy tab auto-fill: opening id + Go)")
  public Tombstone get(@PathVariable long openingId) {
    return service.get(openingId, users.current());
  }

  @PostMapping("/openings/tombstone-search")
  @PreAuthorize(ANY_OPENING_TAB)
  @Operation(summary = "Tombstone Go: find one opening from the criteria (legacy minimum criteria, priority, "
      + "old-vs-new comparison and view security)")
  public Tombstone search(@RequestBody TombstoneSearchRequest request) {
    return service.search(request, users.current());
  }
}
