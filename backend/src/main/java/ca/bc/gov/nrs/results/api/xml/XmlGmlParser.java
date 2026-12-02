package ca.bc.gov.nrs.results.api.xml;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringTokenizer;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.w3c.dom.Element;

/**
 * GML 2.1.2 geometry to JTS, a port of legacy {@code GMLGeometryExtractor} (nr-resultsvc
 * {@code extractors/GMLGeometryExtractor.java}; docs/legacy/esf-submissions.md §2.5) over the DOM instead of SAX
 * events, with its message texts:
 * <ul>
 *   <li>Polygon (outer + inner LinearRings), LinearRing, LineString, Point, Box (two corners to a rectangle),
 *       MultiPolygon, MultiPoint, MultiLineString, MultiGeometry (members built recursively);</li>
 *   <li>{@code gml:coordinates}: tuples separated by spaces, values by commas, CR/LF as spaces; the
 *       {@code decimal}/{@code cs}/{@code ts} attributes are ignored; only {@code 0-9 . , - space} are allowed;
 *       {@code gml:coord} with X/Y/Z; Z is parsed but unused;</li>
 *   <li>the SRID is the number in the outermost geometry's {@code srsName}.</li>
 * </ul>
 * Line numbers are the element's end-tag line, as the SAX locator gave them at {@code endElement}.
 *
 * <p>Fixed legacy defect (§14.3): an {@code srsName} in URL/URN form ({@code ...epsg.xml#42102},
 * {@code urn:ogc:def:crs:EPSG::42102}) was rejected as "not a number"; the trailing number is now read.
 */
public final class XmlGmlParser {

  /** Parse outcome: the geometry (null when any error occurred) and the GML errors in document order. */
  public record Result(Geometry geometry, int srid, List<String> errors) {}

  private final GeometryFactory factory = new GeometryFactory();
  private final List<String> errors = new ArrayList<>();

  private XmlGmlParser() {}

  /** Parses one GML geometry element (the child of {@code extentOf}). */
  public static Result parse(Element geometry) {
    XmlGmlParser p = new XmlGmlParser();
    int srid = p.srid(geometry);
    Geometry g = p.build(geometry);
    if (g != null && p.errors.isEmpty()) {
      g.setSRID(srid);
      return new Result(g, srid, List.of());
    }
    return new Result(null, srid, List.copyOf(p.errors));
  }

  private int srid(Element g) {
    String s = g.getAttribute("srsName");
    if (s == null || s.isEmpty()) return 0;
    String digits = s.substring(Math.max(Math.max(s.lastIndexOf(':'), s.lastIndexOf('#')), s.lastIndexOf('/')) + 1);
    try {
      return Integer.parseInt(digits.trim());
    } catch (NumberFormatException e) {
      errors.add("Invalid EPSG Code: The EPSG code '" + s + "' on line " + XmlNs.startLine(g) + " is not a number.");
      return 0;
    }
  }

  private Geometry build(Element g) {
    String name = local(g);
    switch (name) {
      case "polygon":
        return polygon(g);
      case "linearring": {
        return ring(g);
      }
      case "linestring": {
        Coordinate[] c = coordinates(g);
        if (c == null) return null;
        try {
          return factory.createLineString(c);
        } catch (RuntimeException ex) {
          errors.add("Error constructing a LineString at line " + XmlNs.endLine(g) + "! " + ex.getMessage());
          return null;
        }
      }
      case "point": {
        Coordinate[] c = coordinates(g);
        if (c == null) return null;
        try {
          return factory.createPoint(c[0]);
        } catch (RuntimeException ex) {
          errors.add("Error constructing a Point at line " + XmlNs.endLine(g) + "! " + ex.getMessage());
          return null;
        }
      }
      case "box":
        return box(g);
      case "multipolygon", "multipoint", "multilinestring", "multigeometry":
        return multi(g);
      default:
        errors.add("Error building final Geometry! Unsupported GML element " + g.getLocalName()
            + " at line " + XmlNs.endLine(g) + ".");
        return null;
    }
  }

  private Geometry polygon(Element g) {
    LinearRing outer = null;
    List<LinearRing> inner = new ArrayList<>();
    boolean failed = false;
    for (Element b : XmlNs.children(g)) {
      String n = local(b);
      if (!"outerboundaryis".equals(n) && !"innerboundaryis".equals(n)) continue;
      Element lr = firstGml(b);
      LinearRing r = lr == null ? null : ring(lr);
      if (r == null) {
        failed = true;
      } else if ("outerboundaryis".equals(n)) {
        outer = r;
      } else {
        inner.add(r);
      }
    }
    if (failed) return null;
    try {
      return factory.createPolygon(outer, inner.toArray(new LinearRing[0]));
    } catch (RuntimeException ex) {
      errors.add("Error constructing a Polygon at line " + XmlNs.endLine(g) + "! " + ex.getMessage());
      return null;
    }
  }

  private LinearRing ring(Element lr) {
    Coordinate[] c = coordinates(lr);
    if (c == null) return null;
    try {
      return factory.createLinearRing(c);
    } catch (RuntimeException ex) {
      errors.add("Error constructing a LinearRing at line " + XmlNs.endLine(lr) + "! " + ex.getMessage());
      return null;
    }
  }

  private Geometry box(Element g) {
    Coordinate[] c = coordinates(g);
    if (c == null) return null;
    if (c.length != 2) {
      errors.add("Expected 2 coordinates for the GML Box element but only " + c.length + " found at line "
          + XmlNs.endLine(g) + "!");
      return null;
    }
    try {
      double minx = Math.min(c[0].x, c[1].x);
      double maxx = Math.max(c[0].x, c[1].x);
      double miny = Math.min(c[0].y, c[1].y);
      double maxy = Math.max(c[0].y, c[1].y);
      return factory.createPolygon(new Coordinate[] {
          new Coordinate(minx, miny), new Coordinate(maxx, miny), new Coordinate(maxx, maxy),
          new Coordinate(minx, maxy), new Coordinate(minx, miny)});
    } catch (RuntimeException ex) {
      errors.add("Error constructing a Box! " + ex.getMessage());
      return null;
    }
  }

  private Geometry multi(Element g) {
    List<Geometry> parts = new ArrayList<>();
    boolean failed = false;
    for (Element member : XmlNs.children(g)) {
      Element child = firstGml(member);
      if (child == null) continue;
      Geometry part = build(child);
      if (part == null) {
        failed = true;
      } else {
        parts.add(part);
      }
    }
    if (failed) return null;
    try {
      return factory.buildGeometry(parts);
    } catch (RuntimeException ex) {
      errors.add("Error building final Geometry! " + ex.getMessage());
      return null;
    }
  }

  /** The coordinates of {@code g}: a {@code gml:coordinates} string, or {@code gml:coord} X/Y/Z elements. */
  private Coordinate[] coordinates(Element g) {
    Element coordinates = null;
    List<Element> coords = new ArrayList<>();
    for (Element c : XmlNs.children(g)) {
      String n = local(c);
      if ("coordinates".equals(n)) coordinates = c;
      if ("coord".equals(n)) coords.add(c);
    }
    if (coordinates != null) {
      try {
        return parsePoints(coordinates.getTextContent());
      } catch (IllegalArgumentException ex) {
        errors.add("Error parsing coordinate points at line " + XmlNs.endLine(coordinates) + "! " + ex.getMessage());
        return null;
      }
    }
    List<Coordinate> out = new ArrayList<>();
    boolean failed = false;
    for (Element c : coords) {
      Coordinate xyz = new Coordinate(Double.NaN, Double.NaN, Double.NaN);
      for (Element v : XmlNs.children(c)) {
        String n = local(v);
        if (!"x".equals(n) && !"y".equals(n) && !"z".equals(n)) continue;
        String body = v.getTextContent();
        try {
          double d = Double.parseDouble(body);
          switch (n) {
            case "x" -> xyz.x = d;
            case "y" -> xyz.y = d;
            default -> xyz.setZ(d);
          }
        } catch (NumberFormatException nfe) {
          errors.add("Invalid coordinate specified (" + body + ") at line " + XmlNs.endLine(v) + "!");
          failed = true;
        }
      }
      out.add(xyz);
    }
    return failed ? null : out.toArray(new Coordinate[0]);
  }

  /** Legacy {@code parsePoints}: allowed characters {@code [0-9] . , - space}, CR/LF read as spaces. */
  static Coordinate[] parsePoints(String text) {
    StringBuilder sb = new StringBuilder(text == null ? "" : text);
    for (int t = 0; t < sb.length(); t++) {
      char ch = sb.charAt(t);
      if (ch == '\n' || ch == '\r') {
        sb.setCharAt(t, ' ');
      } else if ((ch >= '0' && ch <= '9') || ch == '.' || ch == ',' || ch == ' ' || ch == '-') {
        continue;
      } else {
        throw new IllegalArgumentException("There is an invalid character [" + ch + "] with code ["
            + (byte) ch + "]");
      }
    }
    List<Coordinate> out = new ArrayList<>();
    StringTokenizer points = new StringTokenizer(sb.toString(), " ", false);
    while (points.hasMoreTokens()) {
      StringTokenizer values = new StringTokenizer(points.nextToken(), ",", false);
      Coordinate c = new Coordinate(Double.NaN, Double.NaN, Double.NaN);
      int dim = 0;
      while (values.hasMoreTokens()) {
        String numb = values.nextToken();
        try {
          double d = Double.parseDouble(numb);
          if (dim == 0) c.x = d;
          else if (dim == 1) c.y = d;
          else if (dim == 2) c.setZ(d);
        } catch (NumberFormatException nfe) {
          throw new IllegalArgumentException("Invalid coordinate specified (" + numb + ")!");
        }
        dim++;
      }
      out.add(c);
    }
    return out.toArray(new Coordinate[0]);
  }

  private static Element firstGml(Element parent) {
    for (Element c : XmlNs.children(parent)) {
      if (XmlNs.GML.equals(c.getNamespaceURI())) return c;
    }
    return null;
  }

  private static String local(Element e) {
    String n = e.getLocalName() == null ? e.getNodeName() : e.getLocalName();
    return n.toLowerCase(Locale.ROOT);
  }
}
