package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.eventtracking.Evt610Description;
import ca.bc.gov.nrs.results.api.eventtracking.Evt610History;
import ca.bc.gov.nrs.results.api.eventtracking.Evt610Service;
import ca.bc.gov.nrs.results.api.eventtracking.Evt615Detail;
import ca.bc.gov.nrs.results.api.eventtracking.Evt615Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS610 Event Tracking History ({@code /results610EventTrackHistAction}), its Event Description
 * popup ({@code /results610EventTrackHistDescrAction}) and RESULTS615 Event Tracking Details
 * ({@code /results615EventTrackDetAction}), for an opening (legacy type O) or a standards regime
 * (type S). Read-only; each is gated by its screen action (VIEW..ADMIN).
 */
@RestController
@RequestMapping(URL.BASE_URL + "/event-tracking")
@Tag(name = "Event tracking", description = "RESULTS610 / RESULTS615 event tracking history and details")
public class EventTrackingController {

  private final Evt610Service history;
  private final Evt615Service details;
  private final UserContextService users;

  public EventTrackingController(Evt610Service history, Evt615Service details, UserContextService users) {
    this.history = history;
    this.details = details;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/events")
  @PreAuthorize("@webade.can('RESULTS610EVENTTRACKHISTACTION')")
  @Operation(summary = "An opening's event history, newest first (RESULTS_610_EVENT_TRACK_HIST type O)")
  public Evt610History openingHistory(@PathVariable long openingId) {
    return history.opening(openingId, users.current());
  }

  @GetMapping("/openings/{openingId}/events/description")
  @PreAuthorize("@webade.can('RESULTS610EVENTTRACKHISTDESCRACTION')")
  @Operation(summary = "The full description of one row of the opening's history (RESULTS610 Event Description)")
  public Evt610Description openingDescription(@PathVariable long openingId,
      @RequestParam(required = false) Long auditEventId,
      @RequestParam(required = false) Long stockingEventHistoryId) {
    return history.openingDescription(openingId, auditEventId, stockingEventHistoryId, users.current());
  }

  @GetMapping("/openings/{openingId}/events/{eventId}")
  @PreAuthorize("@webade.can('RESULTS615EVENTTRACKDETACTION')")
  @Operation(summary = "One audit event of the opening and its details (RESULTS_615_EVENT_TRACK_DET type O)")
  public Evt615Detail openingEvent(@PathVariable long openingId, @PathVariable long eventId) {
    return details.opening(openingId, eventId, users.current());
  }

  @GetMapping("/standards/{standardsId}/events")
  @PreAuthorize("@webade.can('RESULTS610EVENTTRACKHISTACTION')")
  @Operation(summary = "A standards regime's event history, newest first (RESULTS_610_EVENT_TRACK_HIST type S)")
  public Evt610History standardsHistory(@PathVariable long standardsId) {
    return history.standards(standardsId);
  }

  @GetMapping("/standards/{standardsId}/events/description")
  @PreAuthorize("@webade.can('RESULTS610EVENTTRACKHISTDESCRACTION')")
  @Operation(summary = "The full description of one audit event of the regime (RESULTS610 Event Description)")
  public Evt610Description standardsDescription(@PathVariable long standardsId, @RequestParam long auditEventId) {
    return history.standardsDescription(standardsId, auditEventId);
  }

  @GetMapping("/standards/{standardsId}/events/{eventId}")
  @PreAuthorize("@webade.can('RESULTS615EVENTTRACKDETACTION')")
  @Operation(summary = "One audit event of the regime and its details (RESULTS_615_EVENT_TRACK_DET type S)")
  public Evt615Detail standardsEvent(@PathVariable long standardsId, @PathVariable long eventId) {
    return details.standards(standardsId, eventId);
  }
}
