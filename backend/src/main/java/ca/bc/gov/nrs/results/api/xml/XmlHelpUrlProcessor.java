package ca.bc.gov.nrs.results.api.xml;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Legacy {@code agents/resultsagent/HelpUrlProcessor} (docs/legacy/esf-submissions.md §3.5): each
 * {@code %helpURL:<page>:<label>%} token becomes {@code <a target="_blank" href="{help-url}<page>">label</a> } when
 * the WebADE preference {@code enable-help-url-replacement} is true; otherwise the text is returned unchanged.
 *
 * <p>Legacy's {@code help-url} value is not in any repo (§14.2). Configuration: {@code results.xml.help-url.enabled}
 * (default false, so the stored status text keeps the tokens, as legacy did with replacement off) and
 * {@code results.xml.help-url.base} (default blank). The UI turns the tokens into links itself, with the same base
 * URL (see {@link #baseUrl()}), and shows just the label when no base is set.
 */
@Component
public class XmlHelpUrlProcessor {

  static final String BEGIN_TOKEN = "%helpURL";
  static final String END_TOKEN = "%";
  static final String SEPARATOR_TOKEN = ":";

  private final String helpUrl;
  private final boolean enabled;

  public XmlHelpUrlProcessor(@Value("${results.xml.help-url.base:}") String helpUrl,
      @Value("${results.xml.help-url.enabled:false}") boolean enabled) {
    this.helpUrl = helpUrl == null ? "" : helpUrl.trim();
    this.enabled = enabled;
  }

  /** The configured help base URL ("" when none). */
  public String baseUrl() {
    return helpUrl;
  }

  public boolean enabled() {
    return enabled;
  }

  /** {@code HelpUrlProcessor.process}, exactly (including the space after each anchor). */
  public String process(String input) {
    if (!enabled || input == null) return input;
    StringBuilder buff = new StringBuilder();
    int oldIndex = 0;
    int index = input.indexOf(BEGIN_TOKEN);
    while (index != -1) {
      int endIndex = input.indexOf(END_TOKEN, index + 1);
      if (endIndex < 0) break; // legacy threw StringIndexOutOfBounds here; keep the rest as text
      String strToReplace = input.substring(index + 1, endIndex);
      buff.append(input, oldIndex, index);
      buff.append(createAnchor(strToReplace));
      oldIndex = endIndex + 1;
      index = input.indexOf(BEGIN_TOKEN, oldIndex);
    }
    buff.append(input.substring(oldIndex));
    return buff.toString();
  }

  /** {@code helpURL:{page}:{label}}: page between the first and last separator, label after the last. */
  private String createAnchor(String str) {
    int begin = str.indexOf(SEPARATOR_TOKEN);
    int end = str.lastIndexOf(SEPARATOR_TOKEN);
    String page = str.substring(begin + 1, Math.max(begin + 1, end));
    String label = str.substring(end + 1);
    return "<a target=\"_blank\" href=\"" + helpUrl + page + "\">" + label + "</a> ";
  }
}
