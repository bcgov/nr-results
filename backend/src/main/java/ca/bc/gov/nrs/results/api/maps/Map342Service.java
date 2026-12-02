package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS342 Site Plan And Forest Cover Overlay ({@code Results342SpFcOverlayMapAction},
 * {@code RESULTS_342_SP_FC_OVERLAY_MAP.GET}; docs/legacy/screens.md "O335 / O336 / O337 / O342")
 * as a live map: the 335 header with the opening boundary and standards units over the current
 * forest cover polygons. Legacy showed one 'OVL' OPENING_MAP_IMAGE (picked from the 301 map list
 * by its id); live there is only the current overlay, so the image id is not taken.
 */
@Service
public class Map342Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS342SPFCOVERLAYMAPACTION";
  static final String PKG = "RESULTS_342_SP_FC_OVERLAY_MAP";

  private final MapGeoHeaderDao headers;
  private final MapGeoDao geo;
  private final TombstoneService tombstones;

  public Map342Service(MapGeoHeaderDao headers, MapGeoDao geo, TombstoneService tombstones) {
    this.headers = headers;
    this.geo = geo;
    this.tombstones = tombstones;
  }

  @Transactional(readOnly = true)
  public MapGeoView get(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    MapGeoHeader header = MapGeoErrors.one(headers.opening(openingId), PKG, Map335Service.TABLES, false).header();
    // Bottom to top: forest cover polygons, then the site plan (SUs, opening boundary) over them.
    List<MapGeoLayer> layers = List.of(geo.forestCover(openingId, null), geo.standardsUnits(openingId),
        geo.opening(openingId));
    return MapGeoView.of("RESULTS342", "RESULTS342 - Site Plan And Forest Cover Overlay", header, layers);
  }
}
