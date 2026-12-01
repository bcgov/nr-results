package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.stocking.history.StdsHistory313Row;
import ca.bc.gov.nrs.results.api.opening.stocking.history.StdsHistory314Detail;
import ca.bc.gov.nrs.results.api.opening.stocking.history.StdsHistoryService;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS313 Stocking Standards History ({@code /results313StdsHistoryAction}) and RESULTS314
 * Stocking Standard History Details ({@code /results314StdsHistoryDetailAction}). Read-only; each
 * is gated by its screen entry action, which every opening role (VIEW..ADMIN) held.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening stocking history", description = "RESULTS313 / RESULTS314 stocking standards history")
public class StockingHistoryController {

  private final StdsHistoryService service;
  private final UserContextService users;

  public StockingHistoryController(StdsHistoryService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/stocking-history")
  @PreAuthorize("@webade.can('RESULTS313STDSHISTORYACTION')")
  @Operation(summary = "Stocking standard events of the opening, newest first (RESULTS_313_STOCKING_STD_HIS)")
  public List<StdsHistory313Row> list(@PathVariable long openingId) {
    return service.list(openingId, users.current());
  }

  @GetMapping("/openings/{openingId}/stocking-history/{stockingEventHistoryId}")
  @PreAuthorize("@webade.can('RESULTS314STDSHISTORYDETAILACTION')")
  @Operation(summary = "One event's SU against the previous event (RESULTS_314_STCKNG_STD_HIS_DET)")
  public StdsHistory314Detail detail(@PathVariable long openingId, @PathVariable long stockingEventHistoryId,
      @RequestParam(name = "stockingStandardUnitId", required = false) Long stockingStandardUnitId) {
    return service.detail(openingId, stockingEventHistoryId, stockingStandardUnitId, users.current());
  }
}
