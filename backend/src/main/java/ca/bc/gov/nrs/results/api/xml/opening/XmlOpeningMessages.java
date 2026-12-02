package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import java.util.Map;

/**
 * The opening area's message forms (docs/legacy/esf-submissions.md §5 "Fatal vs warning", §7 D.0, §9 C.1, C.10).
 *
 * <ul>
 *   <li>{@code RESULTS_XML_SUBMISSION}'s private {@code insert_errors(key)}: the formatted message of the reference
 *       row whose {@code error_in_string} is the key before the first {@code ':'}; the text after it is dropped and
 *       {@code v_package_name} is never set in VALID_OPENING (XS 940), so nothing is appended. These keys are mapped
 *       to their reference numbers here (Appendix A), giving the same text.</li>
 *   <li>{@code insert_xml_pro_errors(n, suffix)} and {@code insert_xml_errors2(n, suffix)}: number + suffix.</li>
 *   <li>{@code insert_xml_errors(text)}: the raw text.</li>
 *   <li>{@code RESULTS_XML_ERRORS.insert_errors(string, pkg)} (CBOA / milestone error strings in C.2 step 6): the
 *       key form of {@link XmlMessage}.</li>
 * </ul>
 */
final class XmlOpeningMessages {

  /** {@code error_in_string} -> {@code results_error_reference_id} for the keys VALID_OPENING raises. */
  static final Map<String, Integer> VALID_OPENING_KEYS = Map.of(
      "results.web.usr.database.record.PlanningStatus", 313,
      "results.web.usr.database.record.cutblockid", 177,
      XmlOpeningTombstone.MINIMUM_CRITERIA, 178,
      XmlOpeningTombstone.NOT_FOUND, 19,
      XmlOpeningTombstone.TOO_MANY, 180,
      XmlOpeningTombstone.WRONG_LICENSEE, 179,
      "results.esf.error.opening.retired", 330,
      "results.esf.error.opening.amalgmated", 331,
      "results.web.usr.database.record.opening", 42);

  /** {@code v_package_name} of C.2 step 6. */
  static final String STEP_SIX_PACKAGE = "Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.";

  private XmlOpeningMessages() {}

  /** XS private {@code insert_errors(key)} (no package name). */
  static XmlMessage validOpeningKey(String key) {
    Integer n = VALID_OPENING_KEYS.get(key);
    if (n == null) return XmlMessage.key(XmlMessage.Kind.PROCESSING, key, null);
    return XmlMessage.number(XmlMessage.Kind.PROCESSING, n, "");
  }

  /** {@code insert_xml_pro_errors(n, suffix)} (accumulate / process stage). */
  static XmlMessage pro(int n, String suffix) {
    return XmlMessage.number(XmlMessage.Kind.PROCESSING, n, suffix);
  }

  /** {@code insert_xml_errors(text)} into RESULTS_PRO_XML_SUBS_TEMP. */
  static XmlMessage proText(String text) {
    return XmlMessage.literal(XmlMessage.Kind.PROCESSING, text);
  }

  /** {@code insert_xml_errors2(n, suffix)} (RESULTS_OPENING_VALIDATION). */
  static XmlMessage val(int n, String suffix) {
    return XmlMessage.number(XmlMessage.Kind.VALIDATION, n, suffix);
  }

  /** {@code insert_xml_errors2(0, NULL, text)} or a raw insert into RESULTS_VAL_XML_SUBS_TEMP. */
  static XmlMessage valText(String text) {
    return XmlMessage.literal(XmlMessage.Kind.VALIDATION, text);
  }

  /**
   * A legacy error string returned by a called package ({@code key:arg,arg;}) mapped by
   * {@code RESULTS_XML_ERRORS.insert_errors(string, 'Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.')}.
   */
  static XmlMessage calledPackage(RuleViolation v) {
    String key = v.key() + ":" + String.join(",", v.args());
    return XmlMessage.key(XmlMessage.Kind.PROCESSING, key, STEP_SIX_PACKAGE);
  }
}
