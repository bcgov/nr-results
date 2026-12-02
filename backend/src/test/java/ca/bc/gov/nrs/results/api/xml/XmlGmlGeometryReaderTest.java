package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.io.WKTReader;
import org.w3c.dom.Element;

/** GML parsing (legacy GMLGeometryExtractor texts), SRS, reprojection, validate-and-fix (esf-submissions.md §2.5). */
class XmlGmlGeometryReaderTest {

  static final String NS = "xmlns:rst=\"http://www.for.gov.bc.ca/schema/results\""
      + " xmlns:gml=\"http://www.opengis.net/gml\"";

  static Element opening(String items) throws Exception {
    String xml = "<rst:Opening " + NS + ">\n" + items + "\n</rst:Opening>";
    return new XmlDocumentParser().parse(xml.getBytes(StandardCharsets.UTF_8)).getDocumentElement();
  }

  static String definition(String geometry) {
    return "<rst:definedBy><rst:OpeningDefinition><rst:extentOf>" + geometry
        + "</rst:extentOf><rst:actionCode>I</rst:actionCode></rst:OpeningDefinition></rst:definedBy>";
  }

  static final String SQUARE = "<gml:Polygon srsName=\"EPSG:42102\"><gml:outerBoundaryIs><gml:LinearRing>"
      + "<gml:coordinates>0,0 10,0 10,10 0,10 0,0</gml:coordinates></gml:LinearRing></gml:outerBoundaryIs>"
      + "</gml:Polygon>";

  static XmlSpatialFixDao valid() {
    XmlSpatialFixDao f = mock(XmlSpatialFixDao.class);
    when(f.validateAndFix(anyString(), anyInt())).thenAnswer(a -> new XmlSpatialFixDao.Fix(a.getArgument(0), null));
    return f;
  }

  static XmlOpeningWork work(Element opening) {
    return new XmlOpeningWork(null, opening);
  }

  static Element def(Element opening) {
    return XmlNs.path(opening, "definedBy", "OpeningDefinition");
  }

  @Test
  void aPolygonFromCoordinatesIsBcAlbersWkt() throws Exception {
    Element o = opening(definition(SQUARE));
    XmlOpeningWork w = work(o);
    Optional<XmlGeometryValue> g = new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w);
    assertThat(w.messages()).isEmpty();
    assertThat(g).isPresent();
    assertThat(g.get().srid()).isEqualTo(1000003005);
    assertThat(new WKTReader().read(g.get().wkt()).getArea()).isEqualTo(100.0);
  }

  @Test
  void coordElementsAndMultiPolygonsAreRead() throws Exception {
    String multi = "<gml:MultiPolygon srsName=\"EPSG:42102\"><gml:polygonMember><gml:Polygon><gml:outerBoundaryIs>"
        + "<gml:LinearRing><gml:coord><gml:X>0</gml:X><gml:Y>0</gml:Y></gml:coord>"
        + "<gml:coord><gml:X>4</gml:X><gml:Y>0</gml:Y></gml:coord>"
        + "<gml:coord><gml:X>4</gml:X><gml:Y>4</gml:Y><gml:Z>9</gml:Z></gml:coord>"
        + "<gml:coord><gml:X>0</gml:X><gml:Y>0</gml:Y></gml:coord></gml:LinearRing></gml:outerBoundaryIs>"
        + "</gml:Polygon></gml:polygonMember><gml:polygonMember>" + SQUARE.replace(" srsName=\"EPSG:42102\"", "")
            .replace("0,0 10,0 10,10 0,10 0,0", "20,20 30,20 30,30 20,30 20,20")
        + "</gml:polygonMember></gml:MultiPolygon>";
    Element o = opening(definition(multi));
    XmlOpeningWork w = work(o);
    XmlGeometryValue g = new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w).orElseThrow();
    assertThat(w.messages()).isEmpty();
    assertThat(g.wkt()).startsWith("MULTIPOLYGON");
    assertThat(new WKTReader().read(g.wkt()).getArea()).isEqualTo(108.0);
  }

  @Test
  void anInvalidCharacterIsTheLegacyGmlMessageWithItsLine() throws Exception {
    Element o = opening(definition(SQUARE.replace("10,10 0,10", "10;10 0,10")));
    XmlOpeningWork w = work(o);
    assertThat(new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w)).isEmpty();
    assertThat(w.messages()).singleElement().satisfies(m -> {
      assertThat(m.kind()).isEqualTo(XmlMessage.Kind.GML);
      assertThat(m.literal()).isEqualTo(
          "Error parsing coordinate points at line 2! There is an invalid character [;] with code [59]");
    });
  }

  @Test
  void anOpenRingIsALinearRingError() throws Exception {
    Element o = opening(definition(SQUARE.replace("0,10 0,0", "0,10 1,1")));
    XmlOpeningWork w = work(o);
    new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w);
    assertThat(w.messages()).singleElement()
        .satisfies(m -> assertThat(m.literal()).startsWith("Error constructing a LinearRing at line 2! "));
  }

  @Test
  void aBadCoordValueIsAnInvalidCoordinate() throws Exception {
    String bad = "<gml:Polygon srsName=\"EPSG:42102\"><gml:outerBoundaryIs><gml:LinearRing>"
        + "<gml:coord><gml:X>abc</gml:X><gml:Y>0</gml:Y></gml:coord></gml:LinearRing></gml:outerBoundaryIs>"
        + "</gml:Polygon>";
    Element o = opening(definition(bad));
    XmlOpeningWork w = work(o);
    new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w);
    assertThat(w.messages()).extracting(XmlMessage::literal)
        .containsExactly("Invalid coordinate specified (abc) at line 2!");
  }

  @Test
  void noSrsNameIsTheLegacyMessage() throws Exception {
    Element o = opening(definition(SQUARE.replace(" srsName=\"EPSG:42102\"", "")));
    XmlOpeningWork w = work(o);
    assertThat(new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w)).isEmpty();
    assertThat(w.messages()).extracting(XmlMessage::literal)
        .containsExactly("There is no coordinate system specified in the GML");
  }

  @Test
  void aUrlSrsNameIsAcceptedButGarbageIsNotANumber() throws Exception {
    Element ok = opening(definition(SQUARE.replace("EPSG:42102", "http://www.opengis.net/gml/srs/epsg.xml#42102")));
    XmlOpeningWork w = work(ok);
    assertThat(new XmlGmlGeometryReader(valid()).read(def(ok), "Opening", w)).isPresent();
    assertThat(w.messages()).isEmpty();

    Element bad = opening(definition(SQUARE.replace("EPSG:42102", "EPSG:albers")));
    XmlOpeningWork w2 = work(bad);
    new XmlGmlGeometryReader(valid()).read(def(bad), "Opening", w2);
    assertThat(w2.messages()).extracting(XmlMessage::literal)
        .contains("Invalid EPSG Code: The EPSG code 'EPSG:albers' on line 2 is not a number.");
  }

  @Test
  void lonLatIsReprojectedToBcAlbers() throws Exception {
    String wgs = "<gml:Polygon srsName=\"EPSG:4326\"><gml:outerBoundaryIs><gml:LinearRing><gml:coordinates>"
        + "-123.4,48.4 -123.3,48.4 -123.3,48.5 -123.4,48.5 -123.4,48.4</gml:coordinates></gml:LinearRing>"
        + "</gml:outerBoundaryIs></gml:Polygon>";
    Element o = opening(definition(wgs));
    XmlOpeningWork w = work(o);
    XmlGeometryValue g = new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w).orElseThrow();
    Envelope e = new WKTReader().read(g.wkt()).getEnvelopeInternal();
    // Victoria in BC Albers: x ~ 1.19e6, y ~ 3.8e5.
    assertThat(e.getMinX()).isBetween(1_150_000.0, 1_250_000.0);
    assertThat(e.getMinY()).isBetween(350_000.0, 420_000.0);
  }

  @Test
  void anUnknownEpsgCodeIsAReprojectionError() throws Exception {
    Element o = opening(definition(SQUARE.replace("EPSG:42102", "EPSG:999999")));
    XmlOpeningWork w = work(o);
    new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w);
    assertThat(w.messages()).singleElement().satisfies(m -> {
      assertThat(m.kind()).isEqualTo(XmlMessage.Kind.GML);
      assertThat(m.literal()).startsWith("Error while validating/reprojecting/applying precision to geometry: ");
    });
  }

  @Test
  void aFixedGeometryReplacesTheSubmittedOne() throws Exception {
    XmlSpatialFixDao f = mock(XmlSpatialFixDao.class);
    when(f.validateAndFix(anyString(), anyInt()))
        .thenReturn(new XmlSpatialFixDao.Fix("POLYGON ((0 0, 5 0, 5 5, 0 5, 0 0))", null));
    Element o = opening(definition(SQUARE));
    XmlGeometryValue g = new XmlGmlGeometryReader(f).read(def(o), "Opening", work(o)).orElseThrow();
    assertThat(new WKTReader().read(g.wkt()).getArea()).isEqualTo(25.0);
  }

  @Test
  void aSpatialErrorIsAValidationMessageWithTheFeatureKey() throws Exception {
    XmlSpatialFixDao f = mock(XmlSpatialFixDao.class);
    when(f.validateAndFix(anyString(), anyInt())).thenReturn(new XmlSpatialFixDao.Fix(null,
        XmlSpatialFixDao.formatError("ORA-13349: polygon boundary crosses itself")));
    String dist = "<rst:openingID>77</rst:openingID><rst:openingItem><rst:Disturbance><rst:extentOf>" + SQUARE
        + "</rst:extentOf><rst:disturbanceStartDate>2020-01-01</rst:disturbanceStartDate>"
        + "<rst:actionCode>I</rst:actionCode></rst:Disturbance></rst:openingItem>";
    Element o = opening(dist);
    XmlOpeningWork w = work(o);
    XmlGmlGeometryReader reader = new XmlGmlGeometryReader(f);
    reader.parseAll(w);
    reader.validateAll(w);
    assertThat(w.messages()).singleElement().satisfies(m -> {
      assertThat(m.kind()).isEqualTo(XmlMessage.Kind.VALIDATION);
      assertThat(m.literal()).isEqualTo("Disturbance geometry is invalid - ORA-13349: Polygon boundary crosses"
          + " itself.: polygon boundary crosses itself Value: Disturbance from 2020-01-01 to ");
    });
  }

  @Test
  void resultsAreCachedSoAreasSeeNoDuplicateMessages() throws Exception {
    XmlSpatialFixDao f = valid();
    Element o = opening(definition(SQUARE));
    XmlOpeningWork w = work(o);
    XmlGmlGeometryReader reader = new XmlGmlGeometryReader(f);
    reader.parseAll(w);
    reader.validateAll(w);
    Optional<XmlGeometryValue> again = reader.read(def(o), "Opening", w);
    assertThat(again).isPresent();
    assertThat(reader.hasGeometry(def(o), w)).isTrue();
    verify(f, times(1)).validateAndFix(anyString(), anyInt());
  }

  @Test
  void noExtentIsNoGeometry() throws Exception {
    Element o = opening("<rst:definedBy><rst:OpeningDefinition><rst:actionCode>U</rst:actionCode>"
        + "</rst:OpeningDefinition></rst:definedBy>");
    XmlOpeningWork w = work(o);
    assertThat(new XmlGmlGeometryReader(valid()).read(def(o), "Opening", w)).isEmpty();
    assertThat(w.messages()).isEmpty();
  }

  @Test
  void formatErrorMapsTheCommonCodesAndKeepsTheRest() {
    assertThat(XmlSpatialFixDao.formatError("ORA-13356 [Element <1>]"))
        .isEqualTo("ORA-13356: Duplicate points detected. [Element <1>]");
    assertThat(XmlSpatialFixDao.formatError("ORA-13022: x")).isEqualTo("ORA-13367: Polygon crosses itself.: x");
    // Unmapped: legacy appended SUBSTR(in, 10) to the whole input.
    assertThat(XmlSpatialFixDao.formatError("ORA-13028: bad")).isEqualTo("ORA-13028: bad: bad");
  }

  @Test
  void jtsFallbackReportsSelfIntersection() {
    assertThat(XmlSpatialFixDao.jts("POLYGON ((0 0, 10 10, 10 0, 0 10, 0 0))").error()).contains("Self-intersection");
    assertThat(XmlSpatialFixDao.jts("POLYGON ((0 0, 10 0, 10 10, 0 0))").error()).isNull();
  }

  @Test
  void boxesAndPointsParse() throws Exception {
    Element box = opening("<gml:Box srsName=\"EPSG:42102\"><gml:coordinates>5,5 0,0</gml:coordinates></gml:Box>");
    Element b = XmlNs.children(box).get(0);
    assertThat(XmlGmlParser.parse(b).geometry().getArea()).isEqualTo(25.0);
    Element pt = opening("<gml:Point srsName=\"EPSG:42102\"><gml:coordinates>1,2</gml:coordinates></gml:Point>");
    assertThat(XmlGmlParser.parse(XmlNs.children(pt).get(0)).geometry().getGeometryType()).isEqualTo("Point");
    Element badBox = opening("<gml:Box srsName=\"EPSG:42102\"><gml:coordinates>5,5</gml:coordinates></gml:Box>");
    assertThat(XmlGmlParser.parse(XmlNs.children(badBox).get(0)).errors()).singleElement()
        .satisfies(e -> assertThat(e).startsWith("Expected 2 coordinates for the GML Box element but only 1"));
  }
}
