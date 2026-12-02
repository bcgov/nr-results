package ca.bc.gov.nrs.results.api.search.client;

/**
 * One SIL21 row: one per client location. {@code displayName} is what callers
 * receive on Select (legacy Sil21ClientSearchBean.getDisplay_name()).
 */
public record ClientSearchRow(
    String clientNumber,
    String clientAcronym,
    String displayClientNumber,
    String clientName,
    String legalFirstName,
    String legalMiddleName,
    String displayName,
    String clientLocnCode,
    String clientLocnName,
    String city,
    String clientStatusCode) {

  /** client_name, or "name, first middle" when a first name exists. */
  static String displayName(String name, String first, String middle) {
    String n = name == null ? "" : name;
    if (first == null || first.isEmpty()) return n;
    return n + ", " + first + " " + (middle == null ? "" : middle);
  }
}
