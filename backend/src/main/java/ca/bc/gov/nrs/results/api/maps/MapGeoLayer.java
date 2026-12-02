package ca.bc.gov.nrs.results.api.maps;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;

/**
 * One map layer: a GeoJSON FeatureCollection plus the legacy legend entry it stands for.
 *
 * @param id                one of {@link #OPENING}, {@link #STANDARDS_UNITS}, {@link #FOREST_COVER},
 *                          {@link #ACTIVITY}; the frontend styles the layer by it
 * @param title             the legacy legend label ({@code results3xxMapLegend.jpg})
 * @param featureCollection the features
 * @param extent            WGS84 box of the layer's features (null when empty)
 * @param albersExtent      BC Albers box of the layer's features (null when empty)
 */
public record MapGeoLayer(String id, String title, FeatureCollection featureCollection,
    @JsonIgnore MapGeoExtent extent, @JsonIgnore MapGeoExtent albersExtent) {

  /** Silviculture Opening (red outline in the 335 legend). */
  public static final String OPENING = "opening";
  /** Stocking Standards Unit (yellow outline in the 335 legend). */
  public static final String STANDARDS_UNITS = "standardsUnits";
  /** Silviculture Forest Cover (black outline in the 336 legend). */
  public static final String FOREST_COVER = "forestCover";
  /** Activity (black outline in the 337 legend). */
  public static final String ACTIVITY = "activity";

  /** A GeoJSON FeatureCollection. */
  public record FeatureCollection(String type, List<MapGeoFeature> features) {

    public static FeatureCollection of(List<MapGeoFeature> features) {
      return new FeatureCollection("FeatureCollection", List.copyOf(features));
    }
  }

  @JsonIgnore
  public boolean isEmpty() {
    return featureCollection.features().isEmpty();
  }
}
