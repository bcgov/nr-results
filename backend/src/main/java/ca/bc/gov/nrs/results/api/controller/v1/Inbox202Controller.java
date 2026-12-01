package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.inbox.PreviewPreApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** RESULTS202 Inbox Pre-Approve Comment (docs/legacy/screens.md "RESULTS202"): the previewer's comment. */
@RestController
@RequestMapping(URL.BASE_URL + "/inbox")
@Tag(name = "Inbox", description = "RESULTS202 Inbox Pre-Approve Comment")
public class Inbox202Controller {

  /** The popup's one field. */
  public record Inbox202Comment(long resultsInboxPreviewId, String previewerComment) {}

  private final PreviewPreApprovalService previews;

  public Inbox202Controller(PreviewPreApprovalService previews) {
    this.previews = previews;
  }

  @GetMapping("/previews/{ripId}")
  @PreAuthorize("@webade.can('RESULTS202PREVIEWCOMMENTACTION')")
  @Operation(summary = "The pre-approval comment of a RESULTS_INBOX_PREVIEW row")
  public Inbox202Comment comment(@PathVariable long ripId) {
    var p = previews.byId(ripId);
    return new Inbox202Comment(p.resultsInboxPreviewId(), p.previewerComment() == null ? "" : p.previewerComment());
  }
}
