package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcErrorText;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/**
 * Renders an {@link XmlMessage} to the text legacy stored in {@code RESULTS_VAL_XML_SUBS_TEMP} /
 * {@code RESULTS_PRO_XML_SUBS_TEMP} and the agent put in the ESF status message (docs/legacy/esf-submissions.md §3.5,
 * §5 "Fatal vs warning", §9 C.1):
 * <ul>
 *   <li>number: {@code RESULTS_XML_ERRORS.get_formatted_esf_message(n) || suffix};</li>
 *   <li>key: {@code RESULTS_XML_ERRORS.INSERT_ERRORS(key, pkg)} (prod dump lines 385-430);</li>
 *   <li>literal: as is.</li>
 * </ul>
 * Then, for {@link XmlMessage.Kind#PROCESSING} ("application processing errors"), {@code ResultsStatusAgent.composeErrors}
 * looked the text up as a key of the WebADE {@code messages} preference set and used the raw text when it was not a
 * key; those texts are not in any repo (Q9) and live here as {@code results.xml.agent.<key>}.
 *
 * <p>Catalogue text: the {@code results.esf.error.<n>} keys first (the same source as {@link FcErrorText}, the current
 * text after the 4.27/4.28 updates), then the {@code RESULTS_ERROR_REFERENCE} table ({@link XmlErrorReferenceDao}).
 */
@Component
public class XmlMessageRenderer {

  /** {@code '%helpURL:/Index.htm#RESULTS\Electronic_Submissions_Tech_Specs\Error_Messages\errormessage_'}. */
  static final String HELP_PREFIX =
      "%helpURL:/Index.htm#RESULTS\\Electronic_Submissions_Tech_Specs\\Error_Messages\\errormessage_";
  static final String AGENT_PREFIX = "results.xml.agent.";

  private final FcErrorText fcText;
  private final XmlErrorReferenceDao catalogue;
  private final MessageSource messages;

  public XmlMessageRenderer(FcErrorText fcText, XmlErrorReferenceDao catalogue, MessageSource messages) {
    this.fcText = fcText;
    this.catalogue = catalogue;
    this.messages = messages;
  }

  /** The message as the status text showed it (help tokens kept; see {@link XmlHelpUrlProcessor}). */
  public String render(XmlMessage m) {
    String raw;
    if (m.number() != null) {
      raw = formattedById(m.number()) + (m.suffix() == null ? "" : m.suffix());
    } else if (m.key() != null) {
      raw = insertErrors(m.key(), m.packageName());
    } else {
      raw = m.literal() == null ? "" : m.literal();
    }
    if (m.kind() == XmlMessage.Kind.PROCESSING && m.number() == null && m.key() == null) {
      return agentText(raw);
    }
    return raw;
  }

  /** {@code messageProperties.getProperty(err)}, else the raw text. */
  public String agentText(String keyOrText) {
    if (keyOrText == null) return "";
    String t = messages.getMessage(AGENT_PREFIX + keyOrText, null, null, Locale.CANADA);
    return t == null ? keyOrText : t;
  }

  /** {@code get_formatted_esf_message(p_message_number)}. */
  String formattedById(int n) {
    String text = fcText.referenceText(n);
    if (text == null) {
      XmlErrorReferenceDao.Row row = catalogue.byId(n);
      text = row == null ? null : row.out();
    }
    if (text == null) return "NO_DATA_FOUND for Error Number:" + n;
    return HELP_PREFIX + n + ".htm:[" + n + "]% " + text;
  }

  /** {@code get_formatted_esf_message(p_error_string)}: NO_DATA_FOUND / TOO_MANY_ROWS texts as legacy. */
  String formattedByKey(String key) {
    if (key == null) return "NO_DATA_FOUND for Error Number:";
    List<XmlErrorReferenceDao.Row> rows = catalogue.byKey(key);
    if (rows.isEmpty()) return "NO_DATA_FOUND for Error Number:" + key;
    if (rows.size() > 1) return "EXCEPTION for Error Number:" + key;
    int n = rows.get(0).id();
    String text = fcText.referenceText(n);
    return HELP_PREFIX + n + ".htm:[" + n + "]% " + (text == null ? rows.get(0).out() : text);
  }

  /**
   * {@code RESULTS_XML_ERRORS.INSERT_ERRORS}: the key is the text before the first {@code :}; with a package name the
   * rest of the message (colons trimmed) follows after a space, every {@code ,} of the whole becomes {@code ", "}, and
   * the package name is appended after a space; without one, the rest is dropped.
   *
   * <p>Deviation: a message with no {@code :} is looked up whole (legacy looked up NULL and stored
   * "NO_DATA_FOUND for Error Number:"); legacy callers always passed a colon.
   */
  String insertErrors(String message, String packageName) {
    int colon = message.indexOf(':');
    String key = colon < 0 ? message : message.substring(0, colon);
    String formatted = formattedByKey(key);
    if (packageName == null || packageName.isEmpty()) return formatted;
    String rest = colon < 0 ? message : message.substring(colon);
    rest = trimColons(rest);
    String v = (formatted + " " + rest).replace(",", ", ");
    return v + " " + packageName;
  }

  private static String trimColons(String s) {
    int b = 0;
    int e = s.length();
    while (b < e && s.charAt(b) == ':') b++;
    while (e > b && s.charAt(e - 1) == ':') e--;
    return s.substring(b, e);
  }
}
