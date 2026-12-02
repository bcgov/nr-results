package ca.bc.gov.nrs.results.api.notification;

import java.util.List;
import java.util.Map;

/**
 * One legacy RESULTS e-mail.
 *
 * @param template the legacy template base name, e.g. {@code standardsProposalEmail} (nr-results
 *                 {@code webapp/templates/<name>.txt} or {@code resources/<name>.txt})
 * @param to       recipients (blank entries are dropped)
 * @param cc       copy recipients
 * @param values   template placeholder values, keyed by the legacy placeholder names
 */
public record MailMessage(String template, List<String> to, List<String> cc, Map<String, String> values) {

  public MailMessage {
    to = to == null ? List.of() : List.copyOf(to);
    cc = cc == null ? List.of() : List.copyOf(cc);
    values = values == null ? Map.of() : Map.copyOf(values);
  }
}
