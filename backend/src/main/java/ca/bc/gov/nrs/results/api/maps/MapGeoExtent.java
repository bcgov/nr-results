package ca.bc.gov.nrs.results.api.maps;

import java.util.Collection;
import java.util.Objects;

/**
 * A bounding box ({@code min_x, min_y, max_x, max_y}), as the legacy {@code *_MAP_IMAGE} rows
 * stored it for RESULTS_MAP_BOUNDING_VALUES / RESULTS_FCMAP_BOUNDING_VALUES. In WGS84 (lon/lat)
 * for the web map, or in BC Albers (metres) for the legacy MapView {@code &extent=} parameter.
 */
public record MapGeoExtent(double minX, double minY, double maxX, double maxY) {

  /** The box covering both. */
  public MapGeoExtent union(MapGeoExtent o) {
    if (o == null) return this;
    return new MapGeoExtent(Math.min(minX, o.minX), Math.min(minY, o.minY), Math.max(maxX, o.maxX),
        Math.max(maxY, o.maxY));
  }

  /** The box covering every non-null extent; null when there is none (no geometry). */
  public static MapGeoExtent union(Collection<MapGeoExtent> extents) {
    return extents.stream().filter(Objects::nonNull).reduce(MapGeoExtent::union).orElse(null);
  }
}
