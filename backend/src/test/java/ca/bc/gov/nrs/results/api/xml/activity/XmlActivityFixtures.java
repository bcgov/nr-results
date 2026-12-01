package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SpatialMeta;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/** Rows, XML and work fixtures for the activity area tests. */
final class XmlActivityFixtures {

  static final long OPENING = 42L;
  static final long SUBMISSION = 777L;
  static final String USER = "BCEID\\SUBMITTER";
  static final XmlGeometryValue GEOM = new XmlGeometryValue("POLYGON ((0 0, 1 0, 1 1, 0 0))", 1000003005);
  static final String RST = "http://www.for.gov.bc.ca/schema/results";

  private XmlActivityFixtures() {}

  static BigDecimal d(String v) {
    return v == null ? null : new BigDecimal(v);
  }

  static XmlSubmissionContext submission(boolean validationOnly) {
    UserContext u = new UserContext("BCEID\\SUBMITTER", "RESULTS_SUBMITTER", false, null, "", "00012345", "00");
    return new XmlSubmissionContext(SUBMISSION, u, USER, "00012345", "00", 1801L, "file.xml",
        LocalDateTime.of(2026, 11, 2, 10, 0), false, validationOnly);
  }

  /** A work for an {@code rst:Opening} built from the given inner XML. */
  static XmlOpeningWork work(String innerXml) {
    XmlOpeningWork w = new XmlOpeningWork(submission(false), opening(innerXml));
    w.openingId = OPENING;
    return w;
  }

  static Element opening(String innerXml) {
    try {
      DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
      f.setNamespaceAware(true);
      String xml = "<rst:Opening xmlns:rst=\"" + RST + "\" xmlns:mof=\"http://www.for.gov.bc.ca/schema/base\""
          + " xmlns:gml=\"http://www.opengis.net/gml\">" + innerXml + "</rst:Opening>";
      return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
          .getDocumentElement();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String item(String feature) {
    return "<rst:openingItem>" + feature + "</rst:openingItem>";
  }

  /** The message as a short "number|suffix" (or "L|literal" / "K|key|pkg"). */
  static String text(XmlMessage m) {
    if (m.number() != null) return m.number() + "|" + (m.suffix() == null ? "" : m.suffix());
    if (m.key() != null) return "K|" + m.key() + "|" + m.packageName();
    return "L|" + m.literal();
  }

  static List<String> texts(List<XmlMessage> ms) {
    return ms.stream().map(XmlActivityFixtures::text).toList();
  }

  /** A valid planned/actual silviculture activity row. */
  static Row act(Long atu) {
    Row r = new Row();
    r.silviculture = true;
    r.atu = atu;
    r.base = "SP";
    r.tech = "ME";
    r.method = "DISC";
    r.completion = LocalDate.of(2025, 6, 1);
    r.obj1 = "FB";
    r.fund = "BCT";
    r.resultsInd = "Y";
    r.amount = d("10.0");
    r.action = "I";
    r.licensee = "A1";
    return r;
  }

  /** A valid disturbance row. */
  static Row dist(Long atu) {
    Row r = new Row();
    r.silviculture = false;
    r.atu = atu;
    r.base = "DN";
    r.start = LocalDate.of(2025, 1, 1);
    r.completion = LocalDate.of(2025, 6, 1);
    r.resultsInd = "Y";
    r.amount = d("10.0");
    r.action = "I";
    r.licensee = "D1";
    r.file = "A12345";
    r.cp = " ";
    r.block = "1";
    r.dcode = "L";
    r.system = "CLEAR";
    r.phase = "F";
    r.completed = "N";
    return r;
  }

  static PlantRow plant(long atu, String lot, String species, String number) {
    return new PlantRow(atu, lot, species, d(number), null, "Y", USER);
  }

  /** Mutable builder of a {@link SilvicRow}. */
  static final class Row {
    int seq;
    boolean silviculture;
    String licensee;
    Long atu;
    long opening = OPENING;
    String base;
    String tech;
    String method;
    LocalDate start;
    LocalDate completion;
    String obj1;
    String obj2;
    String obj3;
    String fund;
    String fia;
    String resultsInd;
    BigDecimal amount;
    BigDecimal cost;
    String action;
    Long revision = 1L;
    String file;
    String cp;
    String block;
    String dcode;
    String system;
    String variant;
    String phase;
    String completed;
    XmlGeometryValue geometry;
    BigDecimal geometryArea;

    Row set(java.util.function.Consumer<Row> c) {
      c.accept(this);
      return this;
    }

    SilvicRow build() {
      return new SilvicRow(seq, silviculture, licensee, atu, opening, 1801L, base, tech, method, start, completion,
          obj1, obj2, obj3, fund, fia, resultsInd, amount, cost, action, SUBMISSION, USER, revision, file, cp, block,
          dcode, system, variant, phase, completed, geometry, geometryArea, SpatialMeta.NONE);
    }
  }
}
