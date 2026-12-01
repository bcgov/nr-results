package ca.bc.gov.nrs.results.api.search.opening;

import java.util.List;

/**
 * A page of SIL56 results.
 *
 * @param clientName    legacy p_client_name (SIL_GET_CLIENT_NAME of the searched client), or ""
 * @param messages      legacy confirmation messages (text resolved), e.g. "No records found."
 * @param totalElements legacy "N rows returned"
 */
public record OpeningSearchResponse(
    List<OpeningSearchRow> content,
    int page,
    int size,
    long totalElements,
    String clientName,
    List<String> messages) {}
