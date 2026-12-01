package ca.bc.gov.nrs.results.api.notification;

/**
 * Sends legacy RESULTS e-mails (migration plan Q11). Implemented in phase 8.
 */
public interface ResultsMailer {

  /**
   * Queues the message to be sent after the current transaction commits (nothing is sent on rollback; with no
   * transaction it is sent at once). A send failure is logged, never thrown, as legacy did. Honours
   * {@code results.mail.send-enabled}.
   */
  void sendAfterCommit(MailMessage message);
}
