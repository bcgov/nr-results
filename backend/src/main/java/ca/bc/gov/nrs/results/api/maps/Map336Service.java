package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS336 Forest Cover Map ({@code Results336MapAction}, {@code RESULTS_336_FC_HIST_MAP.GET};
 * docs/legacy/screens.md "O335 / O336 / O337 / O342") as a live map of the forest cover polygons
 * (legend "Silviculture Forest Cover").
 *
 * <p>Legacy was keyed by a rendered FOREST_COVER_MAP_IMAGE (from 320 the latest, from 329 the
 * row's image). Live, it is keyed by the land status day: none = the current forest cover (320
 * "Forest Cover Map"), a day = that snapshot (329 Map), current or archived by
 * {@code RESULTS_GET_FOREST_COVER_IND} exactly as RESULTS321 decides (archive unless 'C').
 * The header's Gross Area, Operation and Date come from the land status snapshot as legacy took
 * them from the image's: the latest one on that day, or the latest overall.
 */
@Service
public class Map336Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS336MAPACTION";
  static final String PKG = "RESULTS_336_FC_HIST_MAP";
  static final String TABLES =
      "RESULTS_FC_MAP_IMAGE_VW or OPENING or CUT_BLOCK_OPEN_ADMIN or FOREST_FILE_CLIENT or RESULTS_ELECTRONIC_SUBMISSION";

  private final MapGeoHeaderDao headers;
  private final Map336Dao dao;
  private final MapGeoDao geo;
  private final TombstoneService tombstones;

  public Map336Service(MapGeoHeaderDao headers, Map336Dao dao, MapGeoDao geo, TombstoneService tombstones) {
    this.headers = headers;
    this.dao = dao;
    this.geo = geo;
    this.tombstones = tombstones;
  }

  /** @param landStatusDate YYYY-MM-DD, blank = the current forest cover */
  @Transactional(readOnly = true)
  public MapGeoView get(long openingId, String landStatusDate, UserContext user) {
    tombstones.requireViewable(openingId, user);
    LocalDate day = MapGeoFormats.landStatusDay(landStatusDate);
    boolean historical = day != null && !"C".equals(dao.forestCoverInd(openingId, day));
    LocalDate archiveDay = historical ? day : null;

    // Legacy NO_DATA_FOUND here was "Map image could not be found." (no image row); without
    // images the only cause left is a missing header, reported as 335 / 342 do.
    MapGeoHeaderDao.Row row = MapGeoErrors.one(headers.opening(openingId), PKG, TABLES, false);
    MapGeoHeaderDao.LandStatus ls = headers.landStatus(openingId, day);
    String operation = headers.clientAcronym(row.clientNumber()) + " - " + row.header().clientLocnCode();
    String date = ls != null ? MapGeoFormats.day(ls.date()) : day == null ? "" : day.toString();
    MapGeoHeader header = row.header().withLandStatus(ls == null ? "" : ls.area(), operation, date);

    List<MapGeoLayer> layers = List.of(geo.forestCover(openingId, archiveDay));
    MapGeoView base = MapGeoView.of("RESULTS336", "RESULTS336 - Forest Cover Map", header, layers);
    return new MapGeoView(base.screen(), base.title(), header, List.of(), "", dao.rows(openingId, archiveDay),
        day == null ? "" : day.toString(), historical, layers, base.extent(), base.albersExtent());
  }
}
