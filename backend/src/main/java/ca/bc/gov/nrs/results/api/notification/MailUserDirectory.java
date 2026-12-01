package ca.bc.gov.nrs.results.api.notification;

import java.util.Optional;

/**
 * Legacy {@code new User(application, userId)} (WebADE user lookup): a RESULTS user's e-mail address and
 * display name by user id ({@code IDIR\JSMITH}, {@code BCEID\some.user}). Empty when the user cannot be
 * found (legacy then showed {@code results.web.submittedBy.email.notfound} with the user id).
 *
 * <p>The only implementation today ({@link MailTokenUserDirectory}) knows the signed-in user only, from
 * the access token. Decision e-mails to a submitter who is not the caller need a directory lookup
 * (e.g. the CSS IDIR/BCeID lookup API); see docs/notifications.md, open question.
 */
public interface MailUserDirectory {

  Optional<MailRecipient> find(String userId);
}
