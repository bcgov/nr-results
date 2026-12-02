package ca.bc.gov.nrs.results.api.struct.v1;

import java.util.List;

/**
 * One page of a legacy search: legacy listed 50 rows per page with
 * "N rows returned" (docs/legacy/screens.md 0.5).
 */
public record PagedResult<T>(List<T> content, int page, int size, long totalElements, List<UiMessage> messages) {

  public static final int LEGACY_PAGE_SIZE = 50;
}
