package ca.bc.gov.nrs.results.api.opening.forestcover;

import java.util.List;

/**
 * Outcome of {@link ForestCoverWriter#save}.
 *
 * @param forestCoverIds the new {@code FOREST_COVER_ID} of each draft polygon, in draft order
 * @param exhibitARequested true when a polygon asked for Exhibit A spatial (the screen shows the
 *                          "Map is being rendered" warning; the rendering itself is a later phase)
 */
public record ForestCoverSaveResult(List<Long> forestCoverIds, boolean exhibitARequested) {

  public ForestCoverSaveResult {
    forestCoverIds = forestCoverIds == null ? List.of() : List.copyOf(forestCoverIds);
  }
}
