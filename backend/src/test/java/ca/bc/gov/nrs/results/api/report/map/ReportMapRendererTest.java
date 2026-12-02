package ca.bc.gov.nrs.results.api.report.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.maps.Map336Dao;
import ca.bc.gov.nrs.results.api.maps.MapGeoDao;
import ca.bc.gov.nrs.results.api.maps.MapGeoFeature;
import ca.bc.gov.nrs.results.api.maps.MapGeoLayer;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The report map renderer (WP1, docs/reports.md "WP1 notes") on fixture geometry: the live map's
 * layers, colours and labels fitted to the image, over the basemap when tiles come, geometry only
 * when they don't, and null (never an exception) when there is nothing to draw.
 */
class ReportMapRendererTest {

  // An opening near Squamish (WGS84), two standards units and a forest cover polygon with a hole.
  static final String OPENING = "{\"type\":\"MultiPolygon\",\"coordinates\":[[[[-123.2050,49.9600],[-123.1950,49.9600],"
      + "[-123.1950,49.9660],[-123.2050,49.9660],[-123.2050,49.9600]]]]}";
  static final String SU_A = "{\"type\":\"Polygon\",\"coordinates\":[[[-123.2050,49.9600],[-123.2000,49.9600],"
      + "[-123.2000,49.9660],[-123.2050,49.9660],[-123.2050,49.9600]]]}";
  static final String SU_B = "{\"type\":\"Polygon\",\"coordinates\":[[[-123.2000,49.9600],[-123.1950,49.9600],"
      + "[-123.1950,49.9660],[-123.2000,49.9660],[-123.2000,49.9600]]]}";
  static final String FC = "{\"type\":\"Polygon\",\"coordinates\":[[[-123.2040,49.9610],[-123.1960,49.9610],"
      + "[-123.1960,49.9650],[-123.2040,49.9650],[-123.2040,49.9610]],[[-123.2010,49.9620],[-123.1990,49.9620],"
      + "[-123.1990,49.9640],[-123.2010,49.9640],[-123.2010,49.9620]]]}";

  static MapGeoLayer layer(String id, List<MapGeoFeature> features) {
    return new MapGeoLayer(id, id, MapGeoLayer.FeatureCollection.of(features), null, null);
  }

  static List<MapGeoLayer> sitePlan() {
    return List.of(layer(MapGeoLayer.OPENING, List.of(MapGeoFeature.of(OPENING, Map.of("openingId", "1")))),
        layer(MapGeoLayer.STANDARDS_UNITS, List.of(MapGeoFeature.of(SU_A, Map.of("standardsUnitId", "A")),
            MapGeoFeature.of(SU_B, Map.of("standardsUnitId", "B")))));
  }

  static boolean hasColour(BufferedImage img, Color c, int tolerance) {
    for (int y = 0; y < img.getHeight(); y += 1) {
      for (int x = 0; x < img.getWidth(); x += 1) {
        Color p = new Color(img.getRGB(x, y));
        if (Math.abs(p.getRed() - c.getRed()) <= tolerance && Math.abs(p.getGreen() - c.getGreen()) <= tolerance
            && Math.abs(p.getBlue() - c.getBlue()) <= tolerance) {
          return true;
        }
      }
    }
    return false;
  }

  static void save(BufferedImage img, String name) throws Exception {
    Path out = Path.of("target", "report-maps");
    Files.createDirectories(out);
    ImageIO.write(img, "png", out.resolve(name).toFile());
  }

  @Test
  void drawsTheSitePlanLayersFittedToTheImageWithoutABasemap() throws Exception {
    BufferedImage img = new OpeningMapPainter().paint(sitePlan(), 1050, 675, null);
    assertThat(img).isNotNull();
    assertThat(img.getWidth()).isEqualTo(1050);
    assertThat(img.getHeight()).isEqualTo(675);
    assertThat(hasColour(img, new Color(0xe0, 0, 0), 20)).as("red opening boundary").isTrue();
    assertThat(hasColour(img, new Color(0xe6, 0xc7, 0), 25)).as("yellow SU boundary").isTrue();
    assertThat(hasColour(img, new Color(0x8a, 0x6d, 0), 25)).as("SU label").isTrue();
    // fitted: the corners are background (padding), the centre column crosses the boundary
    assertThat(new Color(img.getRGB(2, 2))).isEqualTo(Color.WHITE);
    save(img, "site-plan-geometry-only.png");
  }

  @Test
  void drawsBasemapTilesUnderTheGeometry() throws Exception {
    BufferedImage tile = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = tile.createGraphics();
    g.setColor(new Color(0x9c, 0xc8, 0x9c));
    g.fillRect(0, 0, 256, 256);
    g.dispose();
    AtomicInteger calls = new AtomicInteger();
    BufferedImage img = new OpeningMapPainter().paint(sitePlan(), 1050, 675, (z, x, y) -> {
      calls.incrementAndGet();
      assertThat(z).isBetween(10, 17);
      return tile;
    });
    assertThat(calls.get()).isPositive();
    assertThat(new Color(img.getRGB(2, 2))).isEqualTo(new Color(0x9c, 0xc8, 0x9c));
    assertThat(hasColour(img, new Color(0xe0, 0, 0), 20)).isTrue();
    save(img, "site-plan-with-basemap.png");
  }

  @Test
  void anUnavailableBasemapGivesTheGeometryOnly() {
    BufferedImage img = new OpeningMapPainter().paint(sitePlan(), 1050, 675, (z, x, y) -> null);
    assertThat(new Color(img.getRGB(2, 2))).isEqualTo(Color.WHITE);
    assertThat(hasColour(img, new Color(0xe0, 0, 0), 20)).isTrue();
    BufferedImage failing = new OpeningMapPainter().paint(sitePlan(), 700, 450, (z, x, y) -> {
      throw new IllegalStateException("no network");
    });
    assertThat(failing).isNotNull();
  }

  @Test
  void forestCoverPolygonsWithHolesAndLabels() throws Exception {
    BufferedImage img = new OpeningMapPainter().paint(
        List.of(layer(MapGeoLayer.FOREST_COVER, List.of(MapGeoFeature.of(FC, Map.of("silvPolygonNo", "12"))))),
        1050, 675, null);
    assertThat(hasColour(img, Color.BLACK, 10)).isTrue();
    save(img, "forest-cover.png");
  }

  @Test
  void nothingToDrawIsNull() {
    assertThat(new OpeningMapPainter().paint(List.of(layer(MapGeoLayer.OPENING, List.of())), 700, 450, null)).isNull();
    assertThat(new OpeningMapPainter().paint(
        List.of(layer(MapGeoLayer.OPENING, List.of(MapGeoFeature.of("{not json", Map.of())))), 700, 450, null)).isNull();
  }

  @Test
  void aPointIsZoomedOutToTheMinimumExtent() {
    BufferedImage img = new OpeningMapPainter().paint(List.of(layer(MapGeoLayer.ACTIVITY,
        List.of(MapGeoFeature.of("{\"type\":\"Point\",\"coordinates\":[-123.2,49.96]}", Map.of())))), 700, 450, null);
    assertThat(img).isNotNull();
  }

  @Test
  void theRendererPicksTheLiveMapScreensLayers() throws Exception {
    MapGeoDao geo = mock(MapGeoDao.class);
    Map336Dao fc = mock(Map336Dao.class);
    List<MapGeoLayer> sp = sitePlan();
    when(geo.opening(1001570L)).thenReturn(sp.get(0));
    when(geo.standardsUnits(1001570L)).thenReturn(sp.get(1));
    MapGeoLayer fcLayer = layer(MapGeoLayer.FOREST_COVER, List.of(MapGeoFeature.of(FC, Map.of("silvPolygonNo", "1"))));
    when(geo.forestCover(any(Long.class), any())).thenReturn(fcLayer);
    when(geo.forestCover(1001570L, null)).thenReturn(fcLayer);
    when(fc.forestCoverInd(1001570L, LocalDate.of(2010, 5, 1))).thenReturn("C");
    when(geo.activity(1001570L, 42L)).thenReturn(layer(MapGeoLayer.ACTIVITY, List.of(MapGeoFeature.of(SU_A, Map.of()))));
    ReportMapRenderer r = new ReportMapRenderer(geo, fc, (OpeningMapPainter.TileSource) null);

    assertThat(r.apply("1001570", ReportMapRenderer.SITE_PLAN)).isNotNull();
    byte[] png = r.png("1001570", "SITE_PLAN");
    assertThat(ImageIO.read(new ByteArrayInputStream(png)).getWidth()).isEqualTo(ReportMapRenderer.WIDTH);

    assertThat(r.apply("1001570", "FOREST_COVER:2010-05-01")).isNotNull();
    verify(geo).forestCover(1001570L, null); // 'C': the current forest cover, as RESULTS336
    when(fc.forestCoverInd(1001570L, LocalDate.of(2009, 1, 2))).thenReturn("H");
    assertThat(r.apply("1001570", "FOREST_COVER:2009-01-02 00:00:00")).isNotNull();
    verify(geo).forestCover(1001570L, LocalDate.of(2009, 1, 2));

    assertThat(r.apply("1001570", "ACTIVITY:42")).isNotNull();
    assertThat(r.apply("1001570", "ACTIVITY")).isNull();
    assertThat(r.apply("1001570", "OTHER")).isNull();
    assertThat(r.apply(null, "SITE_PLAN")).isNull();
    assertThat(r.apply("abc", "SITE_PLAN")).isNull();
    when(geo.opening(anyLong())).thenThrow(new IllegalStateException("db down"));
    assertThat(r.apply("7", "SITE_PLAN")).isNull();
  }

  @Test
  void httpTileSourceIsFailSoft() {
    HttpTileSource none = new HttpTileSource("", java.time.Duration.ofMillis(500));
    assertThat(none.enabled()).isFalse();
    assertThat(none.tile(1, 0, 0)).isNull();
    HttpTileSource unreachable = new HttpTileSource("http://127.0.0.1:9/{z}/{y}/{x}", java.time.Duration.ofMillis(500));
    assertThat(unreachable.tile(1, 0, 0)).isNull();
    assertThat(unreachable.tile(1, 1, 0)).isNull(); // resting: no second attempt
  }
}
