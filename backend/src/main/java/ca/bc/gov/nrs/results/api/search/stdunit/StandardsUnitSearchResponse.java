package ca.bc.gov.nrs.results.api.search.stdunit;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * One 50-row page (the {@code PagedResult} shape) plus the client "Name:"
 * the package returned for the searched client ({@code Sil_Get_Client_Name}).
 */
public record StandardsUnitSearchResponse(
    List<StandardsUnitSearchRow> content,
    int page,
    int size,
    long totalElements,
    List<UiMessage> messages,
    String clientName) {}
