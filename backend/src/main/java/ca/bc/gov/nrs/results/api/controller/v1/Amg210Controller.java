package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationView;
import ca.bc.gov.nrs.results.api.opening.amalgamation.Amg210Requests.DecisionResult;
import ca.bc.gov.nrs.results.api.opening.amalgamation.Amg210Requests.PreApproveRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.Amg210Requests.RejectRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.Amg210Service;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS210 Amalgamation Submission View / Approval ({@code Results210AmgAppAction}; docs/legacy/screens.md
 * "RESULTS210"). Each endpoint is gated by the legacy WebADE action of its button. Details and SP Map are navigation
 * only (gated in the UI by {@code RESULTS210AMGAPPACTION/Details} and {@code /spMap}).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Amalgamation approval", description = "RESULTS210: view, approve, reject or pre-approve an amalgamation")
public class Amg210Controller {

  private final Amg210Service service;
  private final UserContextService users;
  private final MessageSource messages;

  public Amg210Controller(Amg210Service service, UserContextService users, MessageSource messages) {
    this.service = service;
    this.users = users;
    this.messages = messages;
  }

  @GetMapping("/amalgamations/{amalgamationId}")
  @PreAuthorize("@webade.can('RESULTS210AMGAPPACTION')")
  @Operation(summary = "The amalgamation request (legacy RESULTS_210_AMALG_APP GET)")
  public AmalgamationView view(@PathVariable long amalgamationId) {
    return service.view(amalgamationId, users.current());
  }

  @PostMapping("/amalgamations/{amalgamationId}/approve")
  @PreAuthorize("@webade.can('RESULTS210AMGAPPACTION/Approve')")
  @Operation(summary = "Approve: merge the openings into the new one (legacy RESULTS_210_AMALG_APP APPROVE)")
  public DecisionResult approve(@PathVariable long amalgamationId) {
    return result(service.approve(amalgamationId, users.current()));
  }

  @PostMapping("/amalgamations/{amalgamationId}/reject")
  @PreAuthorize("@webade.can('RESULTS210AMGAPPACTION/Not Approve')")
  @Operation(summary = "Not Approve: openings back to APP, new opening deleted (legacy RESULTS_210_AMALG_APP REJECT)")
  public DecisionResult reject(@PathVariable long amalgamationId, @RequestBody(required = false) RejectRequest body) {
    return result(service.reject(amalgamationId, body == null ? null : body.rejectNote(), users.current()));
  }

  @PostMapping("/amalgamations/{amalgamationId}/pre-approve")
  @PreAuthorize("@webade.can('RESULTS210AMGAPPACTION/Pre-Approve')")
  @Operation(summary = "Pre-Approve with an optional comment (legacy RESULTS_INBOX_PREVIEW_PKG SAVE)")
  public AmalgamationView preApprove(@PathVariable long amalgamationId,
      @RequestBody(required = false) PreApproveRequest body) {
    return service.preApprove(amalgamationId, body == null ? null : body.comment(), users.current());
  }

  private DecisionResult result(ApprovalOutcome outcome) {
    return new DecisionResult(outcome.messages().stream().map(this::text).toList());
  }

  private UiMessage text(RuleViolation v) {
    String t = messages.getMessage(v.key(), v.args().toArray(), v.key(), Locale.CANADA);
    return v.severity() == RuleViolation.Severity.ERROR ? UiMessage.error(t) : UiMessage.info(t);
  }
}
