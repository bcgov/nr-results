package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS335 Site Plan Map ({@code Results335SpmapAction.handleGet}, {@code RESULTS_335_SPMAP.GET};
 * docs/legacy/screens.md "O335 / O336 / O337 / O342"), as a live map: the header, the
 * standards-unit table with its Total, and the opening boundary and standards units (legend
 * "Silviculture Opening" / "Stocking Standards Unit") instead of the rendered image.
 */
@Service
public class Map335Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS335SPMAPACTION";
  static final String PKG = "RESULTS_335_SPMAP";
  static final String TABLES =
      "OPENING_MAP_IMAGE or OPENING or CUT_BLOCK_OPEN_ADMIN or FOREST_FILE_CLIENT or RESULTS_ELECTRONIC_SUBMISSION";

  private final MapGeoHeaderDao headers;
  private final Map335Dao dao;
  private final MapGeoDao geo;
  private final TombstoneService tombstones;

  public Map335Service(MapGeoHeaderDao headers, Map335Dao dao, MapGeoDao geo, TombstoneService tombstones) {
    this.headers = headers;
    this.dao = dao;
    this.geo = geo;
    this.tombstones = tombstones;
  }

  @Transactional(readOnly = true)
  public MapGeoView get(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    MapGeoHeader header = MapGeoErrors.one(headers.opening(openingId), PKG, TABLES, false).header();
    List<Map335Unit> units = dao.units(openingId);
    List<MapGeoLayer> layers = List.of(geo.opening(openingId), geo.standardsUnits(openingId));
    MapGeoView base = MapGeoView.of("RESULTS335", "RESULTS335 - Site Plan Map", header, layers);
    return new MapGeoView(base.screen(), base.title(), header, units,
        MapGeoFormats.totalNar(units.stream().map(Map335Unit::netArea).toList()), List.of(), "", false, layers,
        base.extent(), base.albersExtent());
  }
}
