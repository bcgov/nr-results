package ca.bc.gov.nrs.results.api.search.activitycode;

/** SIL67 Activity Code Search criteria (sil67ActivityCodeSearch.jsp): the base code. */
public record ActivityCodeSearchRequest(String silvBaseCode) {

  public ActivityCodeSearchRequest {
    silvBaseCode = silvBaseCode == null ? "" : silvBaseCode;
  }
}
