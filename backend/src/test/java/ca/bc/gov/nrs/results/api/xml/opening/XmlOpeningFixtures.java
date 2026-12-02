package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/** Submission fixtures: a namespace-aware {@code rst:Opening} and the work around it. */
final class XmlOpeningFixtures {

  static final long SUBMISSION = 77001L;
  static final long DISTRICT = 1817L;
  static final String SUBMITTER = "BCEID\\SUBMITTER";
  static final UserContext LICENSEE = new UserContext(SUBMITTER, "RESULTS_SUBMITTER", false, null, "", "00012345", "00");

  private XmlOpeningFixtures() {}

  static XmlSubmissionContext ctx(boolean validationOnly) {
    return new XmlSubmissionContext(SUBMISSION, LICENSEE, SUBMITTER, "00012345", "00", DISTRICT, "file.xml",
        LocalDateTime.of(2026, 11, 30, 9, 0), false, validationOnly);
  }

  static XmlOpeningWork work(String openingBody) {
    return work(openingBody, false);
  }

  static XmlOpeningWork work(String openingBody, boolean validationOnly) {
    return new XmlOpeningWork(ctx(validationOnly), opening(openingBody));
  }

  /** {@code <rst:Opening>body</rst:Opening>}; bare element names are put in the rst namespace. */
  static Element opening(String body) {
    String xml = "<rst:Opening xmlns:rst=\"http://www.for.gov.bc.ca/schema/results\""
        + " xmlns:mof=\"http://www.for.gov.bc.ca/schema/base\">" + body + "</rst:Opening>";
    try {
      DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
      f.setNamespaceAware(true);
      return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
          .getDocumentElement();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** {@code definedBy/OpeningDefinition} with the given children. */
  static String definition(String children) {
    return "<rst:definedBy><rst:OpeningDefinition>" + children + "</rst:OpeningDefinition></rst:definedBy>";
  }

  static String tenure(String licence, String cp, String block, boolean prime) {
    return "<rst:tenureProperty><rst:Tenure><rst:tenureKey><rst:licenceNumber>" + licence + "</rst:licenceNumber>"
        + (cp == null ? "" : "<rst:cuttingPermitID>" + cp + "</rst:cuttingPermitID>")
        + "<rst:cutblock>" + block + "</rst:cutblock></rst:tenureKey><rst:primeLicenceIndicator>" + prime
        + "</rst:primeLicenceIndicator></rst:Tenure></rst:tenureProperty>";
  }

  /** The state after parsing (what resolve sets up). */
  static XmlOpeningState state(XmlOpeningWork w) {
    XmlOpeningState s = XmlOpeningState.of(w);
    s.input = XmlOpeningInput.parse(w.opening());
    return s;
  }

  /** "n:suffix" for numbered messages, the literal / key otherwise. */
  static List<String> rendered(XmlOpeningWork w) {
    return w.messages().stream().map(XmlOpeningFixtures::render).toList();
  }

  static String render(XmlMessage m) {
    if (m.number() != null) return m.number() + ":" + m.suffix();
    if (m.key() != null) return "key " + m.key() + (m.packageName() == null ? "" : " " + m.packageName());
    return m.literal();
  }
}
