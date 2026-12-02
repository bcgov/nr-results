package ca.bc.gov.nrs.results.api.maps;

import com.fasterxml.jackson.annotation.JsonRawValue;
import java.util.Map;

/**
 * One GeoJSON Feature. The geometry is Oracle's {@code SDO_UTIL.TO_GEOJSON} output of the geometry
 * transformed to WGS84 (lon/lat), written into the response as-is.
 *
 * @param type       always {@code "Feature"}
 * @param geometry   the GeoJSON geometry object (raw JSON text produced by the database)
 * @param properties the legacy values shown or labelled on the map (texts, "" for NULL)
 */
public record MapGeoFeature(String type, @JsonRawValue String geometry, Map<String, String> properties) {

  public static MapGeoFeature of(String geometryJson, Map<String, String> properties) {
    return new MapGeoFeature("Feature", geometryJson, properties);
  }
}
