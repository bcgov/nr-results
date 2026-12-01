package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;

/**
 * The legacy package error strings ({@code key[:arg,arg];} per error, as {@code results_atu.get_error_message} and
 * {@code results_land_status} returned them) rebuilt from the shared ports' {@link RuleViolation}s, so an XML
 * message carries the text {@code RESULTS_XML_ERRORS.insert_xml_errors} / {@code insert_errors} stored.
 */
final class XmlActivityErrors {

  private XmlActivityErrors() {}

  /** Every violation as {@code key[:args joined by ','];}. */
  static String legacyText(BusinessRuleException e) {
    StringBuilder b = new StringBuilder();
    for (RuleViolation v : e.getViolations()) b.append(legacyText(v));
    return b.toString();
  }

  static String legacyText(RuleViolation v) {
    StringBuilder b = new StringBuilder(v.key());
    if (v.args() != null && !v.args().isEmpty()) b.append(':').append(String.join(",", v.args()));
    return b.append(';').toString();
  }
}
