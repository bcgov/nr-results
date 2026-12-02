package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.opening.comment.CommentViews;
import ca.bc.gov.nrs.results.api.opening.comment.SilvProjectCommentService;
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
 * RESULTS131 / RESULTS132 for project comments (source PROJ), reached from RESULTS525 "Project Comments". Same
 * WebADE gates as the opening comment screens ({@link OpeningCommentController}): legacy forwarded to the same
 * RESULTS131 / 132 actions.
 */
@RestController
@RequestMapping(URL.BASE_URL + "/projects/{projectId:\\d+}/comments")
@Tag(name = "Project comments", description = "RESULTS131/132 silviculture project comments")
public class ProjectCommentController {

  private final SilvProjectCommentService service;
  private final UserContextService users;

  public ProjectCommentController(SilvProjectCommentService service, UserContextService users) {
    this.service = service;
    this.users = users;
  }

  @GetMapping
  @PreAuthorize("@webade.can('RESULTS131COMMENTLISTACTION') and @webade.can('RESULTS131COMMENTLISTACTION/Go')")
  @Operation(summary = "RESULTS131 Go: the project's comments, optionally of one type")
  public CommentViews.ListView list(@PathVariable long projectId, @RequestParam(required = false) String type) {
    return service.list(projectId, type, users.current());
  }

  @GetMapping("/new")
  @PreAuthorize("@webade.can('RESULTS131COMMENTLISTACTION/Add New')"
      + " or @webade.can('RESULTS132COMMENTEDITORACTION/Add New')")
  @Operation(summary = "RESULTS131/132 Add New: validates the type and returns a blank editor")
  public CommentViews.Detail newComment(@PathVariable long projectId, @RequestParam(required = false) String type) {
    return service.newComment(projectId, type, users.current());
  }

  @GetMapping("/{commentId:\\d+}")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION')")
  @Operation(summary = "RESULTS131 Details / RESULTS132: one project comment")
  public CommentViews.Detail get(@PathVariable long projectId, @PathVariable long commentId,
      @RequestParam(required = false) String type) {
    return service.get(projectId, type, commentId, users.current());
  }

  @PostMapping
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION/Save')")
  @Operation(summary = "RESULTS132 Save of a new project comment (ADD)")
  public CommentViews.Detail add(@PathVariable long projectId, @RequestBody CommentViews.SaveRequest request) {
    CommentViews.SaveRequest r = new CommentViews.SaveRequest(request.source(), request.type(), null, null, null,
        null, request.commentText());
    return service.save(projectId, null, r, users.current());
  }

  @PutMapping("/{commentId:\\d+}")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION/Save')")
  @Operation(summary = "RESULTS132 Save of a project comment (CHANGE, optimistic lock on revisionCount)")
  public CommentViews.Detail change(@PathVariable long projectId, @PathVariable long commentId,
      @RequestBody CommentViews.SaveRequest request) {
    long rc = request.revisionCount() == null ? -1 : request.revisionCount();
    CommentViews.SaveRequest r = new CommentViews.SaveRequest(request.source(), request.type(), null, null, null, rc,
        request.commentText());
    return service.save(projectId, commentId, r, users.current());
  }

  @DeleteMapping("/{commentId:\\d+}")
  @PreAuthorize("@webade.can('RESULTS132COMMENTEDITORACTION/Delete')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "RESULTS132 Delete of a project comment (REMOVE)")
  public void delete(@PathVariable long projectId, @PathVariable long commentId,
      @RequestParam(required = false) String type) {
    service.delete(projectId, type, commentId, users.current());
  }
}
