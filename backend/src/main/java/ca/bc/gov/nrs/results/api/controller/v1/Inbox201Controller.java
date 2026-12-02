package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.inbox.Inbox201ActionResult;
import ca.bc.gov.nrs.results.api.inbox.Inbox201ActionService;
import ca.bc.gov.nrs.results.api.inbox.Inbox201Defaults;
import ca.bc.gov.nrs.results.api.inbox.Inbox201Item;
import ca.bc.gov.nrs.results.api.inbox.Inbox201SearchRequest;
import ca.bc.gov.nrs.results.api.inbox.Inbox201SearchResult;
import ca.bc.gov.nrs.results.api.inbox.Inbox201SearchService;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS201 Inbox Search (docs/legacy/screens.md "RESULTS201 Inbox Search"; docs/inbox.md). Each endpoint is
 * gated by the legacy WebADE action of its button: {@code RESULTS201INBOXSRCHACTION/<button>}.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/inbox")
@Tag(name = "Inbox", description = "RESULTS201 Inbox Search and its row actions")
public class Inbox201Controller {

  /** Approve Selected body: the selected rows, in screen order. */
  public record ApproveSelectedRequest(List<Inbox201Item> items) {}

  /** Not Approve body: the row and the reject reason (legacy getRejectReason popup). */
  public record RejectRequest(Inbox201Item item, String rejectReason) {}

  /** Pre-Approve body: the row and the previewer's comment (legacy confirmPreApprove popup). */
  public record PreApproveRequest(Inbox201Item item, String previewerComment) {}

  private final Inbox201SearchService search;
  private final Inbox201ActionService actions;
  private final UserContextService users;

  public Inbox201Controller(Inbox201SearchService search, Inbox201ActionService actions, UserContextService users) {
    this.search = search;
    this.actions = actions;
    this.users = users;
  }

  @GetMapping("/defaults")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION')")
  @Operation(summary = "Criteria defaults (fresh screen / Clear)")
  public Inbox201Defaults defaults() {
    return search.defaults(users.current());
  }

  @PostMapping("/search")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Search')")
  @Operation(summary = "Search the inbox (all rows, legacy sort, per-row button flags)")
  public Inbox201SearchResult search(@RequestBody Inbox201SearchRequest request) {
    return search.search(request, users.current());
  }

  @PostMapping("/accept")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Accept')")
  @Operation(summary = "Accept a draft opening (DFT to APP)")
  public Inbox201ActionResult accept(@RequestBody Inbox201Item item) {
    return actions.accept(item, users.current());
  }

  @PostMapping("/approve")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Approve')")
  @Operation(summary = "Approve one row (amendment, standards, amalgamation or relief)")
  public Inbox201ActionResult approve(@RequestBody Inbox201Item item) {
    return actions.approve(item, users.current());
  }

  @PostMapping("/approve-selected")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Approve Selected')")
  @Operation(summary = "Approve the selected rows, each in its own transaction")
  public Inbox201ActionResult approveSelected(@RequestBody ApproveSelectedRequest request) {
    return actions.approveSelected(request.items(), users.current());
  }

  @PostMapping("/reject")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Not Approve')")
  @Operation(summary = "Not Approve a row with a reject reason")
  public Inbox201ActionResult reject(@RequestBody RejectRequest request) {
    return actions.reject(request.item(), request.rejectReason(), users.current());
  }

  @PostMapping("/pre-approve")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Pre-Approve')")
  @Operation(summary = "Pre-approve a row with a previewer comment")
  public Inbox201ActionResult preApprove(@RequestBody PreApproveRequest request) {
    return actions.preApprove(request.item(), request.previewerComment(), users.current());
  }

  @PostMapping("/submit")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Submit')")
  @Operation(summary = "Submit an amendment (AMD to SUB)")
  public Inbox201ActionResult submit(@RequestBody Inbox201Item item) {
    return actions.submit(item, users.current());
  }

  @PostMapping("/delete")
  @PreAuthorize("@webade.can('RESULTS201INBOXSRCHACTION/Delete')")
  @Operation(summary = "Delete a draft opening")
  public Inbox201ActionResult delete(@RequestBody Inbox201Item item) {
    return actions.delete(item, users.current());
  }
}
