package ca.bc.gov.nrs.results.api.search.standards;

import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * A {@link PagedResult} of RESULTS501 rows plus the client values the package
 * returned: the client number as resolved by the client field and
 * {@code p_client_name} (SIL_GET_CLIENT_NAME), shown in "Name:".
 */
public record StandardsSearchResponse(
    List<StandardsSearchRow> content,
    int page,
    int size,
    long totalElements,
    List<UiMessage> messages,
    String clientNumber,
    String clientName) {

  static StandardsSearchResponse of(PagedResult<StandardsSearchRow> p, String clientNumber, String clientName) {
    return new StandardsSearchResponse(p.content(), p.page(), p.size(), p.totalElements(), p.messages(),
        clientNumber, clientName);
  }
}
