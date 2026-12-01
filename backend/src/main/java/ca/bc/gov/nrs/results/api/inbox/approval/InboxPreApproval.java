package ca.bc.gov.nrs.results.api.inbox.approval;

import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.Optional;

/**
 * {@code RESULTS_INBOX_PREVIEW_PKG} (pre-approval by a RESULTS_PREVIEW user), shared by RESULTS201, 205, 210 and
 * 108. Implemented by the inbox (phase 8). Runs in the caller's transaction.
 */
public interface InboxPreApproval {

  /**
   * {@code MAINLINE('SAVE')} as ADD: a new pre-approval with the previewer's comment.
   *
   * @return the new {@code RESULTS_INBOX_PREVIEW_ID}
   * @throws ca.bc.gov.nrs.results.api.exception.BusinessRuleException
   *         {@code results.web.usr.database.record.already_preapproved} when one exists for the key
   */
  long preApprove(PreviewKey key, String previewerComment, UserContext user);

  /** The existing pre-approval for the key, if any. */
  Optional<Preview> find(PreviewKey key);

  /** One {@code RESULTS_INBOX_PREVIEW} row. */
  record Preview(long resultsInboxPreviewId, String previewerUserid, java.time.LocalDateTime datePreviewed,
      String previewerComment, long revisionCount) {
  }
}
