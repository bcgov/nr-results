package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.comment.CommentOwner;
import ca.bc.gov.nrs.results.api.opening.comment.CommentService;
import ca.bc.gov.nrs.results.api.opening.comment.CommentViews;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS130 Comment Summary, RESULTS131 Comment List, RESULTS132 Comment
 * Editor, for the comments of an opening and of what hangs under it
 * ({@code source} OPEN, SU with {@code stockingStandardUnitId} (+
 * {@code silvMilestoneType} for MILSTONE), RSLT with {@code activityTreatmentUnitId}).
 * Each endpoint is gated by the legacy WebADE action of its button.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Opening comments", description = "RESULTS130/131/132 silviculture comments")
public class OpeningCommentController {

  private final CommentService service;
  private final UserContextService users;

  public OpeningCommentController(CommentService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping("/openings/{openingId}/comments/summary")
  @PreAuthorize("@webade.can('RESULTS130COMMENTSUMMARYACTION')")
  @Operation(summary = "RESULTS130: opening comment types and whether each has comments")
  public CommentViews.Summary summary(@PathVariable long openingId) {
    return service.summary(openingId, users.current());
  }

  @GetMapping("/openings/{openingId}/comments")
  @PreAuthorize("@webade.can('RESULTS131COMMENTLISTACTION') and @webade.can('RESULTS131COMMENTLISTACTION/Go')")
  @Operation(summary = "RESULTS131 Go: the comments of one owner, optionally of one type")
  public CommentViews.ListView list(
      @PathVariable long openingId,
      @RequestParam(defaultValue = CommentOwner.OPEN) String source,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) Long stockingStandardUnitId,
      @RequestParam(required = false) Long activityTreatmentUnitId,
      @RequestParam(required = false) String silvMilestoneType) {
    return service.list(openingId,
        owner(openingId, source, stockingStandardUnitId, activityTreatmentUnitId, silvMilestoneType), type,
        users.current());
  }

  @GetMapping("/openings/{openingId}/comments/new")
  @PreAuthorize("@webade.can('RESULTS131COMMENTLISTACTION/Add New')"
      + " or @webade.can('RESULTS132COMMENTEDITORACTION/Add New')")
  @Operation(summary = "RESULTS131/132 Add New: validates the type and returns a blank editor")
  public CommentViews.Detail newComment(
      @PathVariable long openingId,
      @RequestParam(defaultValue = CommentOwner.OPEN) String source,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) Long stockingStandardUnitId,
      @RequestParam(required = false) Long activityTreatmentUnitId,
      @RequestParam(required = false) String silvMilestoneType) {
    return service.newComment(openingId,
        owner(openingId, source, stockingStandardUnitId, activityTreatmentUnitId, silvMilestoneType), type,
        users.current());
  }

  @GetMapping("/openings/{openingId}/comments/{commentId:\\d+}")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION')")
  @Operation(summary = "RESULTS131 Details / RESULTS132: one comment")
  public CommentViews.Detail get(
      @PathVariable long openingId,
      @PathVariable long commentId,
      @RequestParam(defaultValue = CommentOwner.OPEN) String source,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) Long stockingStandardUnitId,
      @RequestParam(required = false) Long activityTreatmentUnitId,
      @RequestParam(required = false) String silvMilestoneType) {
    return service.get(openingId,
        owner(openingId, source, stockingStandardUnitId, activityTreatmentUnitId, silvMilestoneType), type,
        commentId, users.current());
  }

  @PostMapping("/openings/{openingId}/comments")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION/Save')")
  @Operation(summary = "RESULTS132 Save of a new comment (ADD)")
  public CommentViews.Detail add(@PathVariable long openingId, @RequestBody CommentViews.SaveRequest request) {
    return service.save(openingId, null, withoutRevision(request), users.current());
  }

  @PutMapping("/openings/{openingId}/comments/{commentId:\\d+}")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION/Save')")
  @Operation(summary = "RESULTS132 Save of an existing comment (CHANGE, optimistic lock on revisionCount)")
  public CommentViews.Detail change(@PathVariable long openingId, @PathVariable long commentId,
      @RequestBody CommentViews.SaveRequest request) {
    long rc = request.revisionCount() == null ? -1 : request.revisionCount();
    CommentViews.SaveRequest r = new CommentViews.SaveRequest(request.source(), request.type(),
        request.stockingStandardUnitId(), request.activityTreatmentUnitId(), request.silvMilestoneType(), rc,
        request.commentText());
    return service.save(openingId, commentId, r, users.current());
  }

  @DeleteMapping("/openings/{openingId}/comments/{commentId:\\d+}")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION/Delete')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "RESULTS132 Delete (REMOVE)")
  public void delete(
      @PathVariable long openingId,
      @PathVariable long commentId,
      @RequestParam(defaultValue = CommentOwner.OPEN) String source,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) Long stockingStandardUnitId,
      @RequestParam(required = false) Long activityTreatmentUnitId,
      @RequestParam(required = false) String silvMilestoneType) {
    service.delete(openingId,
        owner(openingId, source, stockingStandardUnitId, activityTreatmentUnitId, silvMilestoneType), type,
        commentId, users.current());
  }

  private static CommentOwner owner(long openingId, String source, Long ssu, Long atu, String milestone) {
    return new CommentOwner(source, openingId, ssu, atu, milestone, null);
  }

  /** POST is always an ADD (legacy: a blank revision count). */
  private static CommentViews.SaveRequest withoutRevision(CommentViews.SaveRequest r) {
    return new CommentViews.SaveRequest(r.source(), r.type(), r.stockingStandardUnitId(),
        r.activityTreatmentUnitId(), r.silvMilestoneType(), null, r.commentText());
  }
}
