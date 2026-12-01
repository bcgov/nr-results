package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/**
 * The text of a forest cover validation error, as legacy built and showed it.
 *
 * <ul>
 *   <li>{@code RESULTS_XML_ERRORS.get_formatted_esf_message(n)} (body V9.00903): {@code SELECT error_out_string FROM
 *       results_error_reference WHERE results_error_reference_id = n}, returned as
 *       {@code '%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_<n>.htm:[<n>]% '
 *       || error_out_string}; {@code 'NO_DATA_FOUND for Error Number:<n>'} when the id has no row.</li>
 *   <li>{@code INSERT_XML_ERRORS} appended the rule's suffix.</li>
 *   <li>Online, {@code ForestCoverStore.parseMessage} kept the text after the last {@code "]%"} (so it starts with the
 *       space) and showed it as {@code results.web.usr.xml-submission.error} = {@code "{0}."}
 *       (docs/legacy/business-rules-java.md "Forest cover save pipeline").</li>
 * </ul>
 *
 * <p>The {@code error_out_string} catalogue is kept as {@code results.esf.error.<n>} keys in
 * {@code messages/results.properties} (docs/legacy/esf-submissions.md Appendix A, the current text after the 4.27 / 4.28
 * updates). Phase 9 renders the same errors for ESF with {@link #esf}.
 */
@Component
public class FcErrorText {

  /** Legacy {@code ApplicationResources}: {@code results.web.usr.xml-submission.error={0}.} */
  public static final String ONLINE_KEY = "results.web.usr.xml-submission.error";
  static final String CATALOGUE_PREFIX = "results.esf.error.";
  static final String HELP_PREFIX =
      "%helpURL:/Index.htm#RESULTS\\Electronic_Submissions_Tech_Specs\\Error_Messages\\errormessage_";

  private final MessageSource messages;

  public FcErrorText(MessageSource messages) {
    this.messages = messages;
  }

  /** {@code error_out_string} of reference id {@code n}, or null when there is no such row. */
  public String referenceText(int n) {
    return messages.getMessage(CATALOGUE_PREFIX + n, null, null, Locale.CANADA);
  }

  /** The row text exactly as {@code RESULTS_VAL_XML_SUBS_TEMP.errors} held it (the ESF form). */
  public String esf(FcError e) {
    String head;
    if (e.number() == 0) {
      head = e.literal();
    } else {
      String text = referenceText(e.number());
      head = text == null ? "NO_DATA_FOUND for Error Number:" + e.number()
          : HELP_PREFIX + e.number() + ".htm:[" + e.number() + "]% " + text;
    }
    return (head == null ? "" : head) + (e.suffix() == null ? "" : e.suffix());
  }

  /** {@code ForestCoverStore.parseMessage}: the text after the last {@code "]%"}, else all of it. */
  public static String parseMessage(String raw) {
    int end = raw.lastIndexOf("]%");
    return end > 0 ? raw.substring(end + 2) : raw;
  }

  /** The online message: {@code results.web.usr.xml-submission.error} with the parsed text. */
  public RuleViolation online(FcError e) {
    return online(esf(e));
  }

  /** A literal (non-catalogue) error text, as the screen showed it. */
  public static RuleViolation online(String rawText) {
    return RuleViolation.error(ONLINE_KEY, parseMessage(rawText));
  }
}
