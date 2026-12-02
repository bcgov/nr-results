package ca.bc.gov.nrs.results.api.xml;

import java.util.ArrayList;
import java.util.List;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Namespaces of the ESF / RESULTS submission schemas (docs/legacy/esf-submissions.md §2) and small DOM helpers over
 * the parsed (namespace-aware) submission.
 */
public final class XmlNs {

  public static final String ESF = "http://www.for.gov.bc.ca/schema/esf";
  public static final String RST = "http://www.for.gov.bc.ca/schema/results";
  public static final String MOF = "http://www.for.gov.bc.ca/schema/base";
  public static final String GML = "http://www.opengis.net/gml";

  /** DOM user-data key: line of the element's start tag (1-based). */
  public static final String START_LINE = "xml.startLine";
  /** DOM user-data key: line of the element's end tag (legacy extractors reported the SAX locator at endElement). */
  public static final String END_LINE = "xml.endLine";

  private XmlNs() {}

  /** Direct child elements in {@code ns} named {@code local}. */
  public static List<Element> children(Element parent, String ns, String local) {
    List<Element> out = new ArrayList<>();
    if (parent == null) return out;
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && local.equals(e.getLocalName()) && ns.equals(e.getNamespaceURI())) out.add(e);
    }
    return out;
  }

  /** All direct child elements. */
  public static List<Element> children(Element parent) {
    List<Element> out = new ArrayList<>();
    if (parent == null) return out;
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e) out.add(e);
    }
    return out;
  }

  /** The first direct child in {@code ns} named {@code local}, or null. */
  public static Element child(Element parent, String ns, String local) {
    List<Element> c = children(parent, ns, local);
    return c.isEmpty() ? null : c.get(0);
  }

  /** Follows a path of RESULTS-namespace children ({@code rst:a/rst:b}); null when any step is missing. */
  public static Element path(Element from, String... rstLocals) {
    Element e = from;
    for (String l : rstLocals) {
      e = child(e, RST, l);
      if (e == null) return null;
    }
    return e;
  }

  /** Trimmed text of the first RESULTS-namespace child, or null when absent or blank. */
  public static String text(Element parent, String rstLocal) {
    Element e = child(parent, RST, rstLocal);
    return e == null ? null : blankToNull(e.getTextContent());
  }

  public static String blankToNull(String s) {
    if (s == null) return null;
    String t = s.trim();
    return t.isEmpty() ? null : t;
  }

  /** Line of the element's start tag, or 0 when unknown. */
  public static int startLine(Element e) {
    Object v = e == null ? null : e.getUserData(START_LINE);
    return v instanceof Integer i ? i : 0;
  }

  /** Line of the element's end tag, or the start line when unknown. */
  public static int endLine(Element e) {
    Object v = e == null ? null : e.getUserData(END_LINE);
    return v instanceof Integer i ? i : startLine(e);
  }

  /** Legacy {@code toBoolean}: "1" or "true" (any case) is true; anything else non-blank false; blank null (§2.4). */
  public static Boolean bool(String s) {
    String t = blankToNull(s);
    if (t == null) return null;
    return "1".equals(t) || "true".equalsIgnoreCase(t);
  }
}
