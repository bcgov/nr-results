package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SppRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

/** Builders for the standards area tests. */
final class XmlStandardsFixtures {

  static final String RST = "http://www.for.gov.bc.ca/schema/results";
  static final String MOF = "http://www.for.gov.bc.ca/schema/base";
  static final long OPENING = 1000L;
  static final String SUBMITTER = "BCEID\\LICENSEE";
  static final LocalDateTime SUBMITTED = LocalDateTime.of(2024, 3, 5, 10, 30);
  static final XmlGeometryValue GEOM = new XmlGeometryValue("POLYGON ((0 0, 1 0, 1 1, 0 0))", 3005);

  private XmlStandardsFixtures() {}

  static XmlSubmissionContext submission() {
    return new XmlSubmissionContext(77L, new UserContext("BCEID\\LICENSEE", "RESULTS_SUBMITTER", false, null, "",
        "00012345", "00"), SUBMITTER, "00012345", "00", 44L, "file.xml", SUBMITTED, false, false);
  }

  /** An {@code rst:Opening} with the given inner XML (rst default namespace). */
  static Element opening(String inner) {
    try {
      DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
      f.setNamespaceAware(true);
      String xml = "<Opening xmlns=\"" + RST + "\" xmlns:mof=\"" + MOF + "\">" + inner + "</Opening>";
      return f.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** An opening with an OpeningDefinition holding these Standards elements. */
  static Element definition(String action, String standards) {
    return opening("<definedBy><OpeningDefinition><openingCategoryCode>FTML</openingCategoryCode><actionCode>" + action
        + "</actionCode>" + standards + "</OpeningDefinition></definedBy>");
  }

  static XmlOpeningWork work(Element opening, String action) {
    XmlOpeningWork w = new XmlOpeningWork(submission(), opening);
    w.openingId = OPENING;
    w.actionCode = action;
    w.adminDistrictNo = 44L;
    return w;
  }

  static SuRow su(long id, String label) {
    return new SuRow(id, null, OPENING, id + 500, new BigDecimal("10"), "CWH", "vm", "1", null, null, null, null,
        new BigDecimal("5"), label, null, null, null, null, null, 1L, 1L, "N", null, null, null, null, null);
  }

  /** A copy of {@code s} with changed values (null keeps). */
  static SuRow with(SuRow s, Long regime, BigDecimal net, BigDecimal soil, String obligation, Integer delay,
      Integer early, Integer late) {
    return new SuRow(s.ssuId(), regime, s.openingId(), s.ecologyId(), net, s.bgcZone(), s.bgcSubzone(), s.bgcVariant(),
        s.bgcPhase(), s.becSiteSeries(), s.becSiteType(), s.becSeral(), soil, s.standardsUnitId(), delay, obligation,
        early, late, s.rationale(), s.revisionCount(), s.ecoRevisionCount(), s.spatialPresentInd(),
        s.captureMethodCode(), s.dataSourceCode(), s.observationDate(), s.dataQualityComment(), s.geometry());
  }

  static SuRow bec(SuRow s, String zone, String subzone, String variant, String phase, String series, String type,
      String seral) {
    return new SuRow(s.ssuId(), s.regimeId(), s.openingId(), s.ecologyId(), s.netArea(), zone, subzone, variant, phase,
        series, type, seral, s.maxSoil(), s.standardsUnitId(), s.regenDelay(), s.regenObligationInd(),
        s.earlyOffset(), s.lateOffset(), s.rationale(), s.revisionCount(), s.ecoRevisionCount(),
        s.spatialPresentInd(), s.captureMethodCode(), s.dataSourceCode(), s.observationDate(),
        s.dataQualityComment(), s.geometry());
  }

  static SuRow spatial(SuRow s) {
    return new SuRow(s.ssuId(), s.regimeId(), s.openingId(), s.ecologyId(), s.netArea(), s.bgcZone(), s.bgcSubzone(),
        s.bgcVariant(), s.bgcPhase(), s.becSiteSeries(), s.becSiteType(), s.becSeral(), s.maxSoil(),
        s.standardsUnitId(), s.regenDelay(), s.regenObligationInd(), s.earlyOffset(), s.lateOffset(), s.rationale(),
        s.revisionCount(), s.ecoRevisionCount(), "Y", "GPS", "FIELD", null, null, GEOM);
  }

  static SuRow rationale(SuRow s, String text) {
    return new SuRow(s.ssuId(), s.regimeId(), s.openingId(), s.ecologyId(), s.netArea(), s.bgcZone(), s.bgcSubzone(),
        s.bgcVariant(), s.bgcPhase(), s.becSiteSeries(), s.becSiteType(), s.becSeral(), s.maxSoil(),
        s.standardsUnitId(), s.regenDelay(), s.regenObligationInd(), s.earlyOffset(), s.lateOffset(), text,
        s.revisionCount(), s.ecoRevisionCount(), s.spatialPresentInd(), s.captureMethodCode(), s.dataSourceCode(),
        s.observationDate(), s.dataQualityComment(), s.geometry());
  }

  /** A spatial-only SU: no attributes, geometry only. */
  static SuRow spatialOnly(long id, String label) {
    return new SuRow(id, null, OPENING, id + 500, null, null, null, null, null, null, null, null, null, label, null,
        null, null, null, null, 1L, 1L, "Y", null, null, null, null, GEOM);
  }

  static LayerRow layer(long ssu, String label, String code, long layerId) {
    return new LayerRow(OPENING, label, code, layerId, ssu, new BigDecimal("1200"), null, null, null, null, null, null,
        new BigDecimal("10000"), null, null, 1L);
  }

  static SppRow spp(long ssu, String label, String code, long layerId, String species, String pref, String height) {
    return new SppRow(OPENING, label, code, species, layerId, ssu, pref, height == null ? null : new BigDecimal(height),
        1L);
  }

  /** The rendered parts of the messages: "n|suffix", "key:..." or the literal. */
  static List<String> texts(List<XmlMessage> messages) {
    return messages.stream().map(m -> m.number() != null ? m.number() + "|" + m.suffix()
        : m.key() != null ? "key:" + m.key() : m.literal()).toList();
  }
}
