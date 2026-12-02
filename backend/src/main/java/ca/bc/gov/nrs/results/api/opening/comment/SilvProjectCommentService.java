package ca.bc.gov.nrs.results.api.opening.comment;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS131 / RESULTS132 for the comments of a silviculture project (source {@code PROJ}, entered from RESULTS525
 * "Project Comments"; docs/legacy/screens.md "RESULTS131" project mode). Reuses {@link CommentService}'s ports of
 * the three packages; there is no opening, so no tombstone view security and no {@code USER_CAN_UPDATE_OPENING}
 * fence (legacy had none for PROJ either). The project header (project id, status, contractor, org unit) replaces
 * the opening header; a project that does not exist is the legacy {@code record.invalid} of its header GET.
 * Phase 10 (PROJECTS); placed in this package to reuse the package-private comment rules.
 */
@Service
public class SilvProjectCommentService {

  /** The opening id CommentService's helpers take; never used for PROJ. */
  private static final long NO_OPENING = 0L;

  private final CommentService comments;
  private final CommentDao dao;

  public SilvProjectCommentService(CommentService comments, CommentDao dao) {
    this.comments = comments;
    this.dao = dao;
  }

  static CommentOwner owner(long projectId) {
    return new CommentOwner(CommentOwner.PROJ, null, null, null, null, projectId);
  }

  /** RESULTS131 Go / entry: the project's comments, optionally of one type. */
  @Transactional(readOnly = true)
  public CommentViews.ListView list(long projectId, String type, UserContext user) {
    CommentOwner owner = owner(projectId);
    String t = CommentOwner.blankToNull(type);
    new Violations().add(CommentRules.sourceTypeCombination(owner.source(), t, dao::commentTypeSourceXref))
        .throwIfAny();
    CommentHeader header = comments.listHeader(NO_OPENING, owner);
    return new CommentViews.ListView(header, owner.source(), t, comments.statusLocked(header), dao.list(owner, t));
  }

  /** RESULTS131 / 132 Add New: the type checks, then a blank editor. */
  @Transactional(readOnly = true)
  public CommentViews.Detail newComment(long projectId, String type, UserContext user) {
    CommentOwner owner = owner(projectId);
    String t = CommentOwner.blankToNull(type);
    new Violations()
        .add(CommentRules.sourceTypeCombination(owner.source(), t, dao::commentTypeSourceXref))
        .add(CommentRules.typeMandatory(t))
        .throwIfAny();
    return comments.detail(NO_OPENING, owner, t, null);
  }

  /** RESULTS131 Details / RESULTS132: one comment of the project. */
  @Transactional(readOnly = true)
  public CommentViews.Detail get(long projectId, String type, long commentId, UserContext user) {
    return comments.detail(NO_OPENING, owner(projectId), CommentOwner.blankToNull(type), commentId);
  }

  /** RESULTS132 Save: ADD when {@code revisionCount} is null, else CHANGE (R7: a stale change rolls back). */
  @Transactional
  public CommentViews.Detail save(long projectId, Long commentId, CommentViews.SaveRequest req, UserContext user) {
    new Violations()
        .add(CommentRules.commentEntered(req.commentText()))
        .add(CommentRules.commentLength(req.commentText()))
        .throwIfAny();
    CommentOwner owner = owner(projectId);
    String type = CommentOwner.blankToNull(req.type());
    beginWrite(owner, type);
    if (!CommentRules.hasAValue(dao.commentTypeSourceXref(owner.source(), type))) {
      throw new BusinessRuleException(ca.bc.gov.nrs.results.api.exception.RuleViolation.fieldError("type",
          "results.web.error.invalid.value", CommentRules.COMBINATION_LABEL));
    }
    long id;
    if (req.revisionCount() == null) {
      id = comments.add(owner, type, req.commentText(), user);
    } else {
      if (commentId == null) throw new BusinessRuleException(RevisionCheck.modified2());
      id = commentId;
      comments.change(owner, type, id, req.revisionCount(), req.commentText(), user);
    }
    return comments.detail(NO_OPENING, owner, type, id);
  }

  /** RESULTS132 Delete: the link row of the project, then the comment; either missing is {@code record.modified2}. */
  @Transactional
  public void delete(long projectId, String type, long commentId, UserContext user) {
    CommentOwner owner = owner(projectId);
    String t = CommentOwner.blankToNull(type);
    beginWrite(owner, t);
    RevisionCheck.requireOneRow(dao.deleteLink(owner, t, commentId));
    RevisionCheck.requireOneRow(dao.deleteComment(commentId));
  }

  /** The project exists (header GET) and the getSaveAllowed locks (type STOCKING) allow the write. */
  void beginWrite(CommentOwner owner, String type) {
    CommentHeader header = comments.editorHeader(NO_OPENING, owner, type);
    if (CommentRules.stockingType(type) || comments.statusLocked(header)) {
      throw new BusinessRuleException(CommentService.FORBIDDEN);
    }
  }
}
