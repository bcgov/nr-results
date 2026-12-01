package ca.bc.gov.nrs.results.api.search.objective;

/**
 * RESULTS120 criteria (results120ObjectiveSearch.jsp): the Base select,
 * blank for all. RESULTS317 passes its activity's base code.
 */
public record ObjectiveSearchRequest(String silvBaseCode) {

  public ObjectiveSearchRequest {
    silvBaseCode = silvBaseCode == null ? "" : silvBaseCode;
  }
}
