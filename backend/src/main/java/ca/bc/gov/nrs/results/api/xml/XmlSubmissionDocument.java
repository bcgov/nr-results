package ca.bc.gov.nrs.results.api.xml;

import java.util.ArrayList;
import java.util.List;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * Read access to a parsed submission (docs/legacy/esf-submissions.md §2.1, §2.3): the ESF envelope, the RESULTS
 * {@code SubmissionMetadata} and the {@code rst:Opening} elements in file order.
 */
public final class XmlSubmissionDocument {

  private final Document doc;

  public XmlSubmissionDocument(Document doc) {
    this.doc = doc;
  }

  public Document dom() {
    return doc;
  }

  /** The single child of {@code esf:submissionContent} (expected {@code rst:ResultsSubmission}), or null. */
  public Element content() {
    Element root = doc.getDocumentElement();
    Element c = XmlNs.child(root, XmlNs.ESF, "submissionContent");
    if (c == null) return null;
    List<Element> kids = XmlNs.children(c);
    return kids.isEmpty() ? null : kids.get(0);
  }

  /** Legacy {@code checkSchemas} name: the content is a RESULTS submission. */
  public boolean isResultsSubmission() {
    Element c = content();
    return c != null && XmlNs.RST.equals(c.getNamespaceURI()) && "ResultsSubmission".equals(c.getLocalName());
  }

  /** {@code rst:submissionMetadataProperty/rst:SubmissionMetadata}, or null. */
  public Element metadata() {
    return XmlNs.path(content(), "submissionMetadataProperty", "SubmissionMetadata");
  }

  public String districtCode() {
    return XmlNs.text(metadata(), "districtCode");
  }

  public String clientCode() {
    return XmlNs.text(metadata(), "clientCode");
  }

  public String clientLocationCode() {
    return XmlNs.text(metadata(), "clientLocationCode");
  }

  /** {@code validationIndicator} (legacy boolean coercion). */
  public boolean validationIndicator() {
    return Boolean.TRUE.equals(XmlNs.bool(XmlNs.text(metadata(), "validationIndicator")));
  }

  /** {@code esf:submissionMetadata/esf:emailAddress} (ESF's notification address), {@code mailto:} removed. */
  public String esfEmailAddress() {
    Element m = XmlNs.child(doc.getDocumentElement(), XmlNs.ESF, "submissionMetadata");
    Element e = XmlNs.child(m, XmlNs.ESF, "emailAddress");
    String v = e == null ? null : XmlNs.blankToNull(e.getTextContent());
    if (v != null && v.regionMatches(true, 0, "mailto:", 0, 7)) v = v.substring(7);
    return v;
  }

  /** {@code rst:submissionItem/rst:Opening}, in file order. */
  public List<Element> openings() {
    List<Element> out = new ArrayList<>();
    for (Element item : XmlNs.children(content(), XmlNs.RST, "submissionItem")) {
      out.addAll(XmlNs.children(item, XmlNs.RST, "Opening"));
    }
    return out;
  }
}
