package ca.bc.gov.nrs.results.api.search.client;

/** SIL21 Client Search criteria (sil21ClientSearch.jsp). */
public record ClientSearchRequest(
    String clientAcronym, String clientNumber, String clientName, String legalFirstName, String legalMiddleName) {

  public ClientSearchRequest {
    clientAcronym = nz(clientAcronym);
    clientNumber = nz(clientNumber);
    clientName = nz(clientName);
    legalFirstName = nz(legalFirstName);
    legalMiddleName = nz(legalMiddleName);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
