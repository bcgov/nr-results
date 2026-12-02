package ca.bc.gov.nrs.results.api.maps;

import java.util.List;

/**
 * One live map screen (RESULTS335 / 336 / 337 / 342): the legacy header and table plus the layers
 * drawn over the basemap.
 *
 * @param screen          the legacy screen ("RESULTS335", ...)
 * @param title           the legacy page title ("RESULTS335 - Site Plan Map", ...)
 * @param header          the read-only header
 * @param standardsUnits  335: the standards-unit table (empty elsewhere)
 * @param totalNar        335: Total of the net areas ("" when there is no SU or elsewhere)
 * @param polygons        336: the polygon table (empty elsewhere)
 * @param landStatusDate  336: the land status day shown (YYYY-MM-DD), "" for the current forest cover
 * @param historical      336: true when the archived forest cover of that day is shown
 * @param layers          the map layers, bottom to top
 * @param extent          WGS84 box of every feature drawn; null when there is no geometry
 * @param albersExtent    the same box in BC Albers metres, for the legacy MapView {@code &extent=} link
 */
public record MapGeoView(
    String screen,
    String title,
    MapGeoHeader header,
    List<Map335Unit> standardsUnits,
    String totalNar,
    List<Map336Row> polygons,
    String landStatusDate,
    boolean historical,
    List<MapGeoLayer> layers,
    MapGeoExtent extent,
    MapGeoExtent albersExtent) {

  /** A view with the header and layers only (337, 342 base). */
  static MapGeoView of(String screen, String title, MapGeoHeader header, List<MapGeoLayer> layers) {
    return new MapGeoView(screen, title, header, List.of(), "", List.of(), "", false, layers,
        MapGeoExtent.union(layers.stream().map(MapGeoLayer::extent).toList()),
        MapGeoExtent.union(layers.stream().map(MapGeoLayer::albersExtent).toList()));
  }
}
