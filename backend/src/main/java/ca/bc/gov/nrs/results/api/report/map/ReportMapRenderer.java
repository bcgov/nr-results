package ca.bc.gov.nrs.results.api.report.map;

import ca.bc.gov.nrs.results.api.maps.Map336Dao;
import ca.bc.gov.nrs.results.api.maps.MapGeoDao;
import ca.bc.gov.nrs.results.api.maps.MapGeoLayer;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The report map hook (engine parameter {@code P_MAP_RENDERER}, docs/reports.md "WP1 notes"):
 * renders the live map of an opening for the Opening Details report's map subreports, replacing
 * legacy's pre-rendered images fetched from S3 ({@code APP_FDSUTIL.GET_S3_PRESIGNED_URL}; those
 * images are not migrated, USER DECISION). The layers are the live map screens' (maps package):
 *
 * <ul>
 *   <li>{@link #SITE_PLAN}: RESULTS335 Site Plan Map: opening boundary + standards units (SU id labels);</li>
 *   <li>{@link #FOREST_COVER}{@code [:YYYY-MM-DD]}: RESULTS336 Forest Cover Map: the forest cover
 *       polygons (polygon number labels), current, or of that land status day (current or archived
 *       as RESULTS336 decides);</li>
 *   <li>{@link #ACTIVITY}{@code :<atuId>}: RESULTS337 Activity Map: the activity treatment area.</li>
 * </ul>
 *
 * <p>It is a {@code java.util.function.BiFunction<String, String, java.awt.Image>} so a JRXML can
 * declare the parameter with a JDK class only: {@code $P{P_MAP_RENDERER}.apply(openingId, kind)}.
 * Never throws: no geometry or any failure gives null (the layout then prints its "no map image"
 * note), and an unreachable basemap gives the geometry alone.
 */
@Component
public class ReportMapRenderer implements BiFunction<String, String, Image> {

  private static final Logger LOG = LoggerFactory.getLogger(ReportMapRenderer.class);

  public static final String SITE_PLAN = "SITE_PLAN";
  public static final String FOREST_COVER = "FOREST_COVER";
  public static final String ACTIVITY = "ACTIVITY";

  /** Legacy image element (350 x 225 pt) at 3x for print. */
  public static final int WIDTH = 1050;
  public static final int HEIGHT = 675;

  /** The live map's basemap (frontend mapConfig.ts DEFAULT_BASEMAP_URL). */
  public static final String DEFAULT_BASEMAP_URL =
      "https://maps.gov.bc.ca/arcserver/rest/services/province/web_mercator_cache/MapServer/tile/{z}/{y}/{x}";

  private final MapGeoDao geo;
  private final Map336Dao forestCover;
  private final OpeningMapPainter painter = new OpeningMapPainter();
  private final OpeningMapPainter.TileSource tiles;

  @Autowired
  public ReportMapRenderer(MapGeoDao geo, Map336Dao forestCover,
      @Value("${results.reports.basemap-url:" + DEFAULT_BASEMAP_URL + "}") String basemapUrl,
      @Value("${results.reports.basemap-timeout-ms:4000}") long timeoutMs) {
    this(geo, forestCover, basemapUrl == null || basemapUrl.isBlank() ? null
        : new HttpTileSource(basemapUrl, Duration.ofMillis(Math.max(500, timeoutMs))));
  }

  /** @param tiles the basemap, or null for geometry only */
  public ReportMapRenderer(MapGeoDao geo, Map336Dao forestCover, OpeningMapPainter.TileSource tiles) {
    this.geo = geo;
    this.forestCover = forestCover;
    this.tiles = tiles;
  }

  /** {@code kind}: {@code SITE_PLAN}, {@code FOREST_COVER[:YYYY-MM-DD]} or {@code ACTIVITY:<atuId>}. */
  @Override
  public Image apply(String openingId, String kind) {
    return render(openingId, kind);
  }

  /** The map as an image, or null (no geometry, bad arguments, any failure). */
  public BufferedImage render(String openingId, String kind) {
    try {
      if (openingId == null || openingId.isBlank() || kind == null) return null;
      long id = Long.parseLong(openingId.trim());
      List<MapGeoLayer> layers = layers(id, kind.trim());
      if (layers == null) return null;
      return painter.paint(layers, WIDTH, HEIGHT, tiles);
    } catch (RuntimeException | LinkageError | java.awt.AWTError ex) {
      LOG.warn("Report map {} of opening {} not rendered: {}", kind, openingId, ex.toString());
      return null;
    }
  }

  /** The map as PNG bytes, or null. */
  public byte[] png(String openingId, String kind) {
    BufferedImage img = render(openingId, kind);
    if (img == null) return null;
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      ImageIO.write(img, "png", out);
      return out.toByteArray();
    } catch (IOException ex) {
      return null;
    }
  }

  /** The live map screen's layers for {@code kind}; null for an unknown kind. */
  List<MapGeoLayer> layers(long openingId, String kind) {
    int colon = kind.indexOf(':');
    String name = colon < 0 ? kind : kind.substring(0, colon);
    String key = colon < 0 ? "" : kind.substring(colon + 1).trim();
    switch (name) {
      case SITE_PLAN:
        // Map335Service
        return List.of(geo.opening(openingId), geo.standardsUnits(openingId));
      case FOREST_COVER: {
        // Map336Service: a land status day shows the archive unless RESULTS_GET_FOREST_COVER_IND says 'C'
        LocalDate day = key.isEmpty() ? null : LocalDate.parse(key.length() > 10 ? key.substring(0, 10) : key);
        boolean historical = day != null && !"C".equals(forestCover.forestCoverInd(openingId, day));
        return List.of(geo.forestCover(openingId, historical ? day : null));
      }
      case ACTIVITY:
        // Map337Service
        if (key.isEmpty()) return null;
        return List.of(geo.activity(openingId, Long.parseLong(key)));
      default:
        return null;
    }
  }
}
