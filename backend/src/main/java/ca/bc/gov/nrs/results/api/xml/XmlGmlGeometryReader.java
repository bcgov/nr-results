package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.locationtech.jts.geom.CoordinateSequence;
import org.locationtech.jts.geom.CoordinateSequenceFilter;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.PrecisionModel;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.io.WKTWriter;
import org.locationtech.jts.precision.GeometryPrecisionReducer;
import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;
import org.locationtech.proj4j.CoordinateTransform;
import org.locationtech.proj4j.CoordinateTransformFactory;
import org.locationtech.proj4j.ProjCoordinate;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * {@link XmlGeometryReader}: legacy {@code ExtentOfExtractor} + {@code GMLGeometryExtractor} (GML errors) and
 * {@code OpeningProcessor.validateAndFixGeometry} (spatial validation errors), docs/legacy/esf-submissions.md §2.5.
 *
 * <p>Steps for a feature's {@code rst:extentOf} geometry:
 * <ol>
 *   <li>parse ({@link XmlGmlParser}); errors are {@link XmlMessage.Kind#GML};</li>
 *   <li>no {@code srsName}: "There is no coordinate system specified in the GML" (GML);</li>
 *   <li>reprojection to BC Albers when the SRID is not 42102 (legacy BC Albers) or 3005 (its EPSG number), and the
 *       precision model (legacy WebADE {@code precision-model}, value unknown: 1000 = millimetres, the read-back
 *       precision legacy fixed in {@code ResultsSpatialUtilsDAO}); failures are GML errors "Error while
 *       validating/reprojecting/applying precision to geometry: ...";</li>
 *   <li>an empty geometry is no geometry;</li>
 *   <li>database validate-and-fix ({@link XmlSpatialFixDao}); the fixed geometry replaces the submitted one; failures
 *       are {@link XmlMessage.Kind#VALIDATION}: {@code "<Prefix> geometry is invalid - <error> Value: <key>"}.</li>
 * </ol>
 * The result is always stored with Oracle SRID 1000003005 (legacy {@code MofSridConverter}); legacy's silent drop of
 * a geometry whose SRID was not 42102 after reprojection (§14.3) is not ported.
 *
 * <p>Results are cached per feature on the work ({@link #parseAll}/{@link #validateAll} run first, as legacy's
 * extraction and {@code validateAndFixGeometry} did before {@code VALID_OPENING}), so an area calling {@link #read}
 * later gets the same value and no duplicate message.
 */
@Component
public class XmlGmlGeometryReader implements XmlGeometryReader {

  /** Legacy XML BC Albers SRID ({@code MofSridConverter.XML_BCALBERS}). */
  public static final int XML_BC_ALBERS = 42102;
  /** Oracle SRID legacy stored ({@code MofSridConverter.MOF_BCALBERS}). */
  public static final int ORACLE_BC_ALBERS = 1000003005;
  static final double PRECISION_SCALE = 1000;

  private final XmlSpatialFixDao fixer;

  public XmlGmlGeometryReader(XmlSpatialFixDao fixer) {
    this.fixer = fixer;
  }

  /** Per-opening cache: feature element -> state. */
  static final class Cache {
    final Map<Element, Entry> entries = new IdentityHashMap<>();
  }

  static final class Entry {
    Geometry parsed;
    boolean validated;
    XmlGeometryValue value;
  }

  @Override
  public Optional<XmlGeometryValue> read(Element feature, String prefix, XmlOpeningWork w) {
    Entry e = parse(feature, w);
    validate(feature, e, prefix, w);
    return Optional.ofNullable(e.value);
  }

  /** The feature ended up with a geometry (legacy {@code ModelConverter.okToConvert}: geometry not null). */
  public boolean hasGeometry(Element feature, XmlOpeningWork w) {
    Entry e = w.attachment(Cache.class, Cache::new).entries.get(feature);
    return e != null && e.value != null;
  }

  /** Extraction pass: every spatial feature of the opening, in document order (legacy SAX extraction). */
  public void parseAll(XmlOpeningWork w) {
    for (Element f : spatialFeaturesInDocumentOrder(w.opening())) parse(f, w);
  }

  /**
   * {@code OpeningProcessor.validateAndFixGeometry} order: opening definition, its standards units, disturbances,
   * activities, forest cover polygons.
   *
   * <p>Fixed legacy defect: legacy nested the standards units inside {@code if (od.getGeometry() != null)}, so an SU
   * geometry submitted without an opening geometry reached the database unvalidated and unfixed. Every geometry is
   * validated here.
   */
  public void validateAll(XmlOpeningWork w) {
    Element def = XmlNs.path(w.opening(), "definedBy", "OpeningDefinition");
    if (def != null) {
      validate(def, parse(def, w), null, w);
      for (Element sp : XmlNs.children(def, XmlNs.RST, "standardsProperty")) {
        Element su = XmlNs.child(sp, XmlNs.RST, "Standards");
        if (su != null) validate(su, parse(su, w), null, w);
      }
    }
    for (String type : List.of("Disturbance", "SilviculturalActivity", "ForestCoverPolygon")) {
      for (Element item : openingItems(w.opening(), type)) validate(item, parse(item, w), null, w);
    }
  }

  private Entry parse(Element feature, XmlOpeningWork w) {
    Cache cache = w.attachment(Cache.class, Cache::new);
    Entry e = cache.entries.get(feature);
    if (e != null) return e;
    e = new Entry();
    cache.entries.put(feature, e);
    Element extent = XmlNs.child(feature, XmlNs.RST, "extentOf");
    Element geom = extent == null ? null : firstElement(extent);
    if (geom == null) {
      e.validated = true;
      return e;
    }
    XmlGmlParser.Result r = XmlGmlParser.parse(geom);
    r.errors().forEach(msg -> w.add(XmlMessage.literal(XmlMessage.Kind.GML, msg)));
    if (r.geometry() == null) {
      e.validated = true;
      return e;
    }
    if (r.srid() == 0) {
      w.add(XmlMessage.literal(XmlMessage.Kind.GML, "There is no coordinate system specified in the GML"));
      e.validated = true;
      return e;
    }
    try {
      Geometry g = reproject(r.geometry(), r.srid());
      g = GeometryPrecisionReducer.reducePointwise(g, new PrecisionModel(PRECISION_SCALE));
      if (g.isEmpty()) {
        e.validated = true;
        return e;
      }
      e.parsed = g;
    } catch (RuntimeException ex) {
      w.add(XmlMessage.literal(XmlMessage.Kind.GML,
          "Error while validating/reprojecting/applying precision to geometry: " + ex.getMessage()));
      e.validated = true;
    }
    return e;
  }

  private void validate(Element feature, Entry e, String prefix, XmlOpeningWork w) {
    if (e.validated) return;
    e.validated = true;
    XmlSpatialFixDao.Fix fix = fixer.validateAndFix(new WKTWriter().write(e.parsed), ORACLE_BC_ALBERS);
    if (fix.error() != null && !fix.error().isBlank()) {
      w.add(XmlMessage.literal(XmlMessage.Kind.VALIDATION, spatialError(feature, prefix, fix.error(), w)));
      return;
    }
    String wkt = fix.wkt() == null ? new WKTWriter().write(e.parsed) : fix.wkt();
    try {
      Geometry fixed = new WKTReader().read(wkt);
      fixed = GeometryPrecisionReducer.reducePointwise(fixed, new PrecisionModel(PRECISION_SCALE));
      e.value = new XmlGeometryValue(new WKTWriter().write(fixed), ORACLE_BC_ALBERS);
    } catch (ParseException ex) {
      e.value = new XmlGeometryValue(wkt, ORACLE_BC_ALBERS);
    }
  }

  /** {@code OpeningProcessor.formatSpatialError}: {@code "<Prefix> geometry is invalid - <error> Value: <key>"}. */
  static String spatialError(Element feature, String prefix, String error, XmlOpeningWork w) {
    String local = feature.getLocalName();
    String p;
    String value;
    switch (local == null ? "" : local) {
      case "OpeningDefinition" -> {
        p = "Opening";
        value = XmlFeatureKeys.opening(w.opening(), w.openingId);
      }
      case "Standards" -> {
        p = "Standards Unit";
        value = String.valueOf(XmlNs.text(feature, "standardsUnitID"));
      }
      case "Disturbance" -> {
        p = "Disturbance";
        value = XmlFeatureKeys.disturbance(feature);
      }
      case "SilviculturalActivity" -> {
        p = "Activity";
        value = XmlFeatureKeys.activity(feature);
      }
      case "ForestCoverPolygon" -> {
        p = "Forest Cover Polygon";
        value = XmlFeatureKeys.forestCoverPolygon(feature);
      }
      default -> {
        p = prefix;
        value = "";
      }
    }
    StringBuilder sb = new StringBuilder();
    if (p != null && !p.isBlank()) {
      sb.append(p).append(" g");
    } else {
      sb.append('G');
    }
    return sb.append("eometry is invalid - ").append(error).append(" Value: ").append(value).toString();
  }

  /** To BC Albers (EPSG:3005) unless the source already is. */
  static Geometry reproject(Geometry g, int srid) {
    if (srid == XML_BC_ALBERS || srid == 3005) return g;
    CRSFactory crs = new CRSFactory();
    CoordinateReferenceSystem from = crs.createFromName("EPSG:" + srid);
    CoordinateReferenceSystem to = crs.createFromName("EPSG:3005");
    CoordinateTransform t = new CoordinateTransformFactory().createTransform(from, to);
    Geometry copy = g.copy();
    copy.apply(new CoordinateSequenceFilter() {
      @Override
      public void filter(CoordinateSequence seq, int i) {
        ProjCoordinate out = t.transform(new ProjCoordinate(seq.getX(i), seq.getY(i)), new ProjCoordinate());
        seq.setOrdinate(i, 0, out.x);
        seq.setOrdinate(i, 1, out.y);
      }

      @Override
      public boolean isDone() {
        return false;
      }

      @Override
      public boolean isGeometryChanged() {
        return true;
      }
    });
    return copy;
  }

  /** Features that may carry {@code rst:extentOf}, in document order. */
  static List<Element> spatialFeaturesInDocumentOrder(Element opening) {
    List<Element> out = new ArrayList<>();
    Element def = XmlNs.path(opening, "definedBy", "OpeningDefinition");
    if (def != null) {
      out.add(def);
      for (Element sp : XmlNs.children(def, XmlNs.RST, "standardsProperty")) {
        Element su = XmlNs.child(sp, XmlNs.RST, "Standards");
        if (su != null) out.add(su);
      }
    }
    for (Element item : XmlNs.children(opening, XmlNs.RST, "openingItem")) {
      Element f = firstElement(item);
      if (f != null && XmlNs.child(f, XmlNs.RST, "extentOf") != null) out.add(f);
    }
    return out;
  }

  /** The {@code rst:openingItem} features of one type, in document order. */
  public static List<Element> openingItems(Element opening, String localName) {
    List<Element> out = new ArrayList<>();
    for (Element item : XmlNs.children(opening, XmlNs.RST, "openingItem")) {
      out.addAll(XmlNs.children(item, XmlNs.RST, localName));
    }
    return out;
  }

  private static Element firstElement(Element parent) {
    List<Element> c = XmlNs.children(parent);
    return c.isEmpty() ? null : c.get(0);
  }
}
