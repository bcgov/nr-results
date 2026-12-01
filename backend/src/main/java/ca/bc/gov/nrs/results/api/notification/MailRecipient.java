package ca.bc.gov.nrs.results.api.notification;

/**
 * Who an e-mail goes to, as legacy {@code EmailNotification} resolved it.
 *
 * @param email address ({@code ""} when none is on file)
 * @param name  legacy {@code toRecipientName}: the user's display name, or {@code "<code> - <name>"} for an
 *              org unit inbox; fills {@code ${TO_RECIPIENT}}
 */
public record MailRecipient(String email, String name) {

  public MailRecipient {
    email = email == null ? "" : email.trim();
    name = name == null ? "" : name;
  }

  public boolean hasEmail() {
    return !email.isEmpty();
  }
}
