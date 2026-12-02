package ca.bc.gov.nrs.results.api.search.activity;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * A page of RESULTS105 results: the {@code PagedResult} shape plus the
 * client name the package returned.
 *
 * @param clientName legacy p_client_name (SIL_GET_CLIENT_NAME of the searched client), or ""
 * @param messages   legacy confirmations, e.g. "No records found."
 */
public record ActivitySearchResponse(
    List<ActivitySearchRow> content,
    int page,
    int size,
    long totalElements,
    String clientName,
    List<UiMessage> messages) {}
