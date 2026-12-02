package ca.bc.gov.nrs.results.api.report.map;

import ca.bc.gov.nrs.results.api.maps.MapGeoFeature;
import ca.bc.gov.nrs.results.api.maps.MapGeoLayer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Draws the live map of an opening (USER DECISION Q12 for the report maps, docs/reports.md "WP1
 * notes") with JTS + Java2D: the same layers, colours and labels as the application's live map
 * ({@code frontend/src/pages/maps/LiveMap.tsx}, {@code mapConfig.ts} {@code LAYER_STYLES}) in Web
 * Mercator, fitted to the features with the live map's 24 px padding, over the BC Government
 * basemap tiles when a {@link TileSource} provides them (geometry only otherwise).
 *
 * <p>Pure: no database, no network of its own; thread-safe.
 */
public final class OpeningMapPainter {

  private static final Logger LOG = LoggerFactory.getLogger(OpeningMapPainter.class);

  /** Web Mercator (EPSG:3857) sphere radius and the zoom 0 tile resolution (m/px). */
  static final double R = 6378137.0;
  static final double ZOOM0_RESOLUTION = 2 * Math.PI * R / 256;
  /** The basemap's max zoom (mapConfig.ts BASEMAP_MAX_ZOOM). */
  static final int MAX_ZOOM = 17;
  /** Live map's fitBounds padding (CSS px, at the reference width). */
  static final int PADDING = 24;
  /** The width (CSS px) the live map's line weights are drawn for; weights scale with the image width. */
  static final double REFERENCE_WIDTH = 700;
  /** Smallest extent fitted (m), so a tiny or point geometry is not zoomed past the basemap. */
  static final double MIN_EXTENT = 150;
  /** At most this many basemap tiles per image. */
  static final int MAX_TILES = 48;

  static final String ATTRIBUTION = "Base map © Government of British Columbia, DataBC";

  /** Basemap tiles ({@code {z}/{x}/{y}} XYZ scheme); returns null for a tile it can't provide. */
  @FunctionalInterface
  public interface TileSource {
    BufferedImage tile(int z, int x, int y);
  }

  /** mapConfig.ts LAYER_STYLES (+ the label colours of Maps.scss). */
  record Style(Color color, float weight, float fillOpacity, String label, Color labelColor) {}

  static final Map<String, Style> STYLES = Map.of(
      MapGeoLayer.OPENING, new Style(new Color(0xe0, 0x00, 0x00), 3f, 0f, null, null),
      MapGeoLayer.STANDARDS_UNITS, new Style(new Color(0xe6, 0xc7, 0x00), 2f, 0f, "standardsUnitId", new Color(0x8a, 0x6d, 0x00)),
      MapGeoLayer.FOREST_COVER, new Style(Color.BLACK, 1.5f, 0f, "silvPolygonNo", Color.BLACK),
      MapGeoLayer.ACTIVITY, new Style(Color.BLACK, 2.5f, 0.08f, null, null));

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final GeometryFactory GF = new GeometryFactory();
  private static final Font LABEL_FONT = loadFont();

  /** One feature to draw: its geometry in Web Mercator metres and its label (or null). */
  record Shape2(Geometry geometry, String label) {}

  /**
   * Paints {@code layers} (bottom to top) into a {@code width} x {@code height} image; null when
   * the layers have no geometry (nothing to fit). Never throws for a bad tile; a feature whose
   * GeoJSON can't be read is skipped.
   */
  public BufferedImage paint(List<MapGeoLayer> layers, int width, int height, TileSource tiles) {
    List<List<Shape2>> shapes = new ArrayList<>();
    Envelope env = new Envelope();
    for (MapGeoLayer layer : layers) {
      List<Shape2> list = new ArrayList<>();
      Style style = STYLES.get(layer.id());
      for (MapGeoFeature f : layer.featureCollection().features()) {
        Geometry g = mercator(f.geometry());
        if (g == null || g.isEmpty()) continue;
        String label = style != null && style.label() != null && f.properties() != null ? f.properties().get(style.label()) : null;
        list.add(new Shape2(g, label == null || label.isBlank() ? null : label));
        env.expandToInclude(g.getEnvelopeInternal());
      }
      shapes.add(list);
    }
    if (env.isNull()) return null;
    if (env.getWidth() < MIN_EXTENT || env.getHeight() < MIN_EXTENT) {
      double cx = env.centre().x;
      double cy = env.centre().y;
      double half = MIN_EXTENT / 2;
      env.expandToInclude(cx - half, cy - half);
      env.expandToInclude(cx + half, cy + half);
    }

    double k = width / REFERENCE_WIDTH; // CSS px -> image px
    double pad = PADDING * k;
    double scale = Math.min((width - 2 * pad) / env.getWidth(), (height - 2 * pad) / env.getHeight()); // px per metre
    // centre the features: the view (in metres) the image covers
    double viewW = width / scale;
    double viewH = height / scale;
    double minX = env.centre().x - viewW / 2;
    double maxY = env.centre().y + viewH / 2;
    AffineTransform toPixels = new AffineTransform(scale, 0, 0, -scale, -minX * scale, maxY * scale);

    BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = img.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, width, height);
      boolean basemap = tiles != null && drawBasemap(g, tiles, minX, maxY, scale, width, height);

      for (int i = 0; i < layers.size(); i++) {
        Style s = STYLES.getOrDefault(layers.get(i).id(), new Style(Color.BLACK, 2f, 0f, null, null));
        g.setStroke(new BasicStroke((float) (s.weight() * k), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (Shape2 sh : shapes.get(i)) {
          Shape path = toPixels.createTransformedShape(path(sh.geometry()));
          if (s.fillOpacity() > 0 && sh.geometry().getDimension() == 2) {
            g.setColor(new Color(s.color().getRed(), s.color().getGreen(), s.color().getBlue(), Math.round(s.fillOpacity() * 255)));
            g.fill(path);
          }
          g.setColor(s.color());
          g.draw(path);
        }
      }
      // labels on top, as the live map's permanent tooltips
      for (int i = 0; i < layers.size(); i++) {
        Style s = STYLES.get(layers.get(i).id());
        if (s == null || s.label() == null) continue;
        for (Shape2 sh : shapes.get(i)) {
          if (sh.label() == null) continue;
          Point p = sh.geometry().getInteriorPoint();
          double[] xy = {p.getX(), p.getY()};
          toPixels.transform(xy, 0, xy, 0, 1);
          drawLabel(g, sh.label(), xy[0], xy[1], (float) (12 * k), s.labelColor());
        }
      }
      if (basemap) {
        drawAttribution(g, width, height, (float) Math.max(8, 9 * k));
      }
    } finally {
      g.dispose();
    }
    return img;
  }

  // ------------------------------------------------------------ basemap

  /** Draws the tiles covering the view; false (and nothing drawn) when the source gives none. */
  static boolean drawBasemap(Graphics2D g, TileSource tiles, double minX, double maxY, double scale, int width, int height) {
    double resolution = 1 / scale; // m per image px
    int z = (int) Math.floor(Math.log(ZOOM0_RESOLUTION / resolution) / Math.log(2));
    z = Math.max(0, Math.min(MAX_ZOOM, z));
    double span = 2 * Math.PI * R / (1 << z); // metres per tile
    double viewMaxX = minX + width / scale;
    double viewMinY = maxY - height / scale;
    int x0 = (int) Math.floor((minX + Math.PI * R) / span);
    int x1 = (int) Math.floor((viewMaxX + Math.PI * R) / span);
    int y0 = (int) Math.floor((Math.PI * R - maxY) / span);
    int y1 = (int) Math.floor((Math.PI * R - viewMinY) / span);
    int n = 1 << z;
    if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) > MAX_TILES) return false;
    boolean any = false;
    for (int ty = Math.max(0, y0); ty <= Math.min(n - 1, y1); ty++) {
      for (int tx = x0; tx <= x1; tx++) {
        BufferedImage t;
        try {
          t = tiles.tile(z, Math.floorMod(tx, n), ty);
        } catch (RuntimeException ex) {
          LOG.debug("Basemap tile {}/{}/{} failed: {}", z, tx, ty, ex.getMessage());
          t = null;
        }
        if (t == null) {
          if (!any) return false; // the source is unavailable: geometry only
          continue;
        }
        double tileMinX = tx * span - Math.PI * R;
        double tileMaxY = Math.PI * R - ty * span;
        int px = (int) Math.floor((tileMinX - minX) * scale);
        int py = (int) Math.floor((maxY - tileMaxY) * scale);
        int size = (int) Math.ceil(span * scale) + 1;
        g.drawImage(t, px, py, size, size, null);
        any = true;
      }
    }
    return any;
  }

  private static void drawAttribution(Graphics2D g, int width, int height, float size) {
    try {
      Font f = LABEL_FONT.deriveFont(Font.PLAIN, size);
      FontMetrics fm = g.getFontMetrics(f);
      int w = fm.stringWidth(ATTRIBUTION) + 8;
      int h = fm.getHeight() + 2;
      g.setColor(new Color(255, 255, 255, 190));
      g.fillRect(width - w, height - h, w, h);
      g.setColor(new Color(0x33, 0x33, 0x33));
      g.setFont(f);
      g.drawString(ATTRIBUTION, width - w + 4, height - fm.getDescent() - 1);
    } catch (RuntimeException | LinkageError | java.awt.AWTError ex) { // a headless box without font support: no attribution text
      LOG.debug("Map attribution not drawn: {}", ex.toString());
    }
  }

  private static void drawLabel(Graphics2D g, String text, double x, double y, float size, Color color) {
    try {
      Font f = LABEL_FONT.deriveFont(Font.BOLD, size);
      TextLayout tl = new TextLayout(text, f, g.getFontRenderContext());
      double w = tl.getBounds().getWidth();
      double h = tl.getAscent() - tl.getDescent();
      Shape outline = tl.getOutline(AffineTransform.getTranslateInstance(x - w / 2, y + h / 2));
      g.setStroke(new BasicStroke(size / 4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(new Color(255, 255, 255, 220)); // halo, for legibility over the basemap
      g.draw(outline);
      g.setColor(color);
      g.fill(outline);
    } catch (RuntimeException | LinkageError | java.awt.AWTError ex) {
      LOG.debug("Map label not drawn: {}", ex.toString());
    }
  }

  private static Font loadFont() {
    try (InputStream in = OpeningMapPainter.class.getResourceAsStream("/fonts/LiberationSans-Bold.ttf")) {
      if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (Exception ex) {
      LOG.debug("Liberation Sans not loaded for map labels: {}", ex.toString());
    }
    return new Font(Font.SANS_SERIF, Font.BOLD, 12);
  }

  // ------------------------------------------------------------ geometry

  /** Java2D path of a geometry in Web Mercator metres (polygon holes by the even-odd rule). */
  static Shape path(Geometry geom) {
    Path2D.Double p = new Path2D.Double(Path2D.WIND_EVEN_ODD);
    append(p, geom);
    return p;
  }

  private static void append(Path2D.Double p, Geometry geom) {
    if (geom instanceof Polygon poly) {
      ring(p, poly.getExteriorRing(), true);
      for (int i = 0; i < poly.getNumInteriorRing(); i++) ring(p, poly.getInteriorRingN(i), true);
    } else if (geom instanceof LineString line) {
      ring(p, line, false);
    } else if (geom instanceof Point pt) {
      double r = 4; // metres; a point is drawn as a small square
      p.moveTo(pt.getX() - r, pt.getY() - r);
      p.lineTo(pt.getX() + r, pt.getY() - r);
      p.lineTo(pt.getX() + r, pt.getY() + r);
      p.lineTo(pt.getX() - r, pt.getY() + r);
      p.closePath();
    } else {
      for (int i = 0; i < geom.getNumGeometries(); i++) {
        Geometry part = geom.getGeometryN(i);
        if (part != geom) append(p, part);
      }
    }
  }

  private static void ring(Path2D.Double p, LineString line, boolean close) {
    Coordinate[] c = line.getCoordinates();
    if (c.length == 0) return;
    p.moveTo(c[0].x, c[0].y);
    for (int i = 1; i < c.length; i++) p.lineTo(c[i].x, c[i].y);
    if (close) p.closePath();
  }

  /** A GeoJSON geometry (WGS84 lon/lat, as {@code SDO_UTIL.TO_GEOJSON} writes it) in Web Mercator metres; null if unreadable. */
  static Geometry mercator(String geojson) {
    if (geojson == null || geojson.isBlank()) return null;
    try {
      return geometry(JSON.readTree(geojson));
    } catch (RuntimeException ex) {
      LOG.debug("Unreadable GeoJSON geometry skipped: {}", ex.getMessage());
      return null;
    }
  }

  private static Geometry geometry(JsonNode n) {
    String type = n.path("type").asString("");
    JsonNode c = n.path("coordinates");
    return switch (type) {
      case "Point" -> GF.createPoint(coord(c));
      case "MultiPoint" -> GF.createMultiPointFromCoords(coords(c));
      case "LineString" -> GF.createLineString(coords(c));
      case "MultiLineString" -> {
        LineString[] ls = new LineString[c.size()];
        for (int i = 0; i < c.size(); i++) ls[i] = GF.createLineString(coords(c.get(i)));
        yield GF.createMultiLineString(ls);
      }
      case "Polygon" -> polygon(c);
      case "MultiPolygon" -> {
        Polygon[] ps = new Polygon[c.size()];
        for (int i = 0; i < c.size(); i++) ps[i] = polygon(c.get(i));
        yield GF.createMultiPolygon(ps);
      }
      case "GeometryCollection" -> {
        JsonNode gs = n.path("geometries");
        Geometry[] parts = new Geometry[gs.size()];
        for (int i = 0; i < gs.size(); i++) parts[i] = geometry(gs.get(i));
        yield GF.createGeometryCollection(parts);
      }
      default -> throw new IllegalArgumentException("GeoJSON type " + type);
    };
  }

  private static Polygon polygon(JsonNode rings) {
    LinearRing shell = ring(rings.get(0));
    LinearRing[] holes = new LinearRing[Math.max(0, rings.size() - 1)];
    for (int i = 1; i < rings.size(); i++) holes[i - 1] = ring(rings.get(i));
    return GF.createPolygon(shell, holes);
  }

  private static LinearRing ring(JsonNode c) {
    Coordinate[] cs = coords(c);
    if (cs.length > 0 && !cs[0].equals2D(cs[cs.length - 1])) { // close an unclosed ring
      Coordinate[] closed = java.util.Arrays.copyOf(cs, cs.length + 1);
      closed[cs.length] = new Coordinate(cs[0]);
      cs = closed;
    }
    return GF.createLinearRing(cs);
  }

  private static Coordinate[] coords(JsonNode c) {
    Coordinate[] out = new Coordinate[c.size()];
    for (int i = 0; i < c.size(); i++) out[i] = coord(c.get(i));
    return out;
  }

  /** lon/lat -> Web Mercator metres (latitude clamped to the projection's +-85.0511). */
  static Coordinate coord(JsonNode c) {
    double lon = c.get(0).asDouble();
    double lat = Math.max(-85.0511, Math.min(85.0511, c.get(1).asDouble()));
    return new Coordinate(R * Math.toRadians(lon), R * Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)));
  }
}
