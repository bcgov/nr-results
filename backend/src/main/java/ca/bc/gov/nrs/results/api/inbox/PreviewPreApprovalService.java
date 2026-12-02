package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code RESULTS_INBOX_PREVIEW_PKG} (docs/legacy/plsql-catalog.md "RESULTS_INBOX_PREVIEW_PKG";
 * docs/legacy/screens.md "RESULTS202"): {@code MAINLINE('SAVE')} as ADD for a pre-approval and {@code GET}.
 *
 * <p>Not ported: {@code CHANGE} (every legacy caller sent an existing rip id without its revision count, so it
 * always ended in "record modified": a preview could never be edited) and {@code REMOVE} (no Java caller).
 * Callers pass no id, so SAVE is always ADD here.
 *
 * <p>Fix (register): the comment is checked against the column's 2000 characters
 * ({@code results.web.error.invalid.length}); legacy let the INSERT fail with an "unexpected" error.
 */
@Service
public class PreviewPreApprovalService implements InboxPreApproval {

  static final String ALREADY = "results.web.usr.database.record.already_preapproved";
  static final String PKG = "RESULTS_INBOX_PREVIEW_PKG";
  static final String TABLE = "RESULTS_INBOX_PREVIEW";
  /** RESULTS_INBOX_PREVIEW.PREVIEWER_COMMENT VARCHAR2(2000). */
  static final int COMMENT_MAX = 2000;

  private final PreviewDao dao;

  public PreviewPreApprovalService(PreviewDao dao) {
    this.dao = dao;
  }

  /**
   * ADD: an existing row for the key (any number of them: legacy swallowed TOO_MANY_ROWS with the id already
   * fetched) is {@code already_preapproved}; otherwise a new row by the user with the comment.
   */
  @Override
  @Transactional
  public long preApprove(PreviewKey key, String previewerComment, UserContext user) {
    requireOneType(key);
    String comment = previewerComment == null || previewerComment.isEmpty() ? null : previewerComment;
    if (comment != null && comment.length() > COMMENT_MAX) {
      throw new BusinessRuleException(RuleViolation.fieldError("previewerComment", "results.web.error.invalid.length",
          "Comment", Integer.toString(COMMENT_MAX)));
    }
    if (!dao.byKey(key).isEmpty()) {
      throw new BusinessRuleException(RuleViolation.error(ALREADY));
    }
    return dao.insert(key, comment, user.userId());
  }

  /** GET by key: one row or none; more than one is legacy's {@code record.toomany}. */
  @Override
  @Transactional(readOnly = true)
  public Optional<Preview> find(PreviewKey key) {
    requireOneType(key);
    List<Preview> rows = dao.byKey(key);
    if (rows.size() > 1) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.toomany", PKG, "GET",
          TABLE));
    }
    return rows.stream().findFirst();
  }

  /**
   * RESULTS202 {@code handleGet}: GET by {@code RESULTS_INBOX_PREVIEW_ID}; none is legacy's
   * {@code record.invalid:RESULTS_INBOX_PREVIEW_PKG,ADD,RESULTS_INBOX_PREVIEW} (sic, "ADD").
   */
  @Transactional(readOnly = true)
  public Preview byId(long resultsInboxPreviewId) {
    List<Preview> rows = dao.byId(resultsInboxPreviewId);
    if (rows.isEmpty()) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.invalid", PKG, "ADD",
          TABLE));
    }
    return rows.get(0);
  }

  /** Exactly the fields of one inbox type are set (an empty key would match every row). */
  static void requireOneType(PreviewKey k) {
    int types = 0;
    if (k.openingId() != null || k.openingAmendmentNumber() != null) types++;
    if (k.standardsRegimeId() != null) types++;
    if (k.silvReliefApplicationId() != null) types++;
    if (k.openingAmalgamationId() != null) types++;
    if (types != 1 || (k.openingId() == null) != (k.openingAmendmentNumber() == null)) {
      throw new IllegalArgumentException("A preview key sets the fields of exactly one inbox type: " + k);
    }
  }
}
