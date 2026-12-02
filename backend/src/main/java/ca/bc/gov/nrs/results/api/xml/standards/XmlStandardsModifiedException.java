package ca.bc.gov.nrs.results.api.xml.standards;

/**
 * A keyed write of the standards area matched no row (register R7: legacy's row packages only noted it in a
 * package error string that RESULTS_PROCESS_XML never read). The area turns it into the legacy
 * {@code modified_record} text "The record in table T has been previously modified by another user."
 */
class XmlStandardsModifiedException extends RuntimeException {

  private final String table;

  XmlStandardsModifiedException(String table) {
    super("The record in table " + table + " has been previously modified by another user.");
    this.table = table;
  }

  String table() {
    return table;
  }
}
