package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS337 Activity Map ({@code Results337ActivityMapAction}, {@code RESULTS_337_ACTIVITY_MAP.GET};
 * docs/legacy/screens.md "O335 / O336 / O337 / O342") as a live map of the activity's treatment
 * area (legend "Activity"). The header adds Completion Date and Area Treated. The header columns are
 * mapped by name, so legacy's positional binding mix-up (the GUID, activity area and error message
 * shifted, plsql-catalog "Probable Java binding bug") does not arise.
 */
@Service
public class Map337Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS337ACTIVITYMAPACTION";
  static final String PKG = "RESULTS_337_ACTIVITY_MAP";
  static final String TABLES = "ACTIVITY_TREATMENT_UNIT or ACTIVITY_TU_MAP_IMAGE or OPENING or CUT_BLOCK_OPEN_ADMIN"
      + " or FOREST_FILE_CLIENT or RESULTS_ELECTRONIC_SUBMISSION";

  private final MapGeoHeaderDao headers;
  private final MapGeoDao geo;
  private final TombstoneService tombstones;

  public Map337Service(MapGeoHeaderDao headers, MapGeoDao geo, TombstoneService tombstones) {
    this.headers = headers;
    this.geo = geo;
    this.tombstones = tombstones;
  }

  @Transactional(readOnly = true)
  public MapGeoView get(long openingId, long atuId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    MapGeoHeader header = MapGeoErrors.one(headers.activity(openingId, atuId), PKG, TABLES, true).header();
    return MapGeoView.of("RESULTS337", "RESULTS337 - Activity Map", header, List.of(geo.activity(openingId, atuId)));
  }
}
