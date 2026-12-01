package ca.bc.gov.nrs.results.api.xml.opening;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * DOM access the way the legacy extractors read the submission (docs/legacy/esf-submissions.md §2.4,
 * {@code extractors/ResultsExtractor}): elements are matched by local name, case-insensitively; values are the
 * element text, and a blank value is NULL ({@code DAOStoredProcedure.setString} bound a blank string as NULL). Numbers,
 * dates and booleans are whitespace-collapsed as the XSD types are; a value that does not parse is NULL, as the
 * extractors' {@code toInt}/{@code toDouble}/{@code toDate} left it.
 */
final class XmlOpeningDom {

  private XmlOpeningDom() {}

  /** The first direct child element with this local name, or null. */
  static Element child(Element parent, String localName) {
    if (parent == null) return null;
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && localName.equalsIgnoreCase(local(e))) return e;
    }
    return null;
  }

  /** Every direct child element with this local name, in document order. */
  static List<Element> children(Element parent, String localName) {
    List<Element> out = new ArrayList<>();
    if (parent == null) return out;
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && localName.equalsIgnoreCase(local(e))) out.add(e);
    }
    return out;
  }

  /** {@code parent/wrapper/item} for every wrapper (association properties such as {@code tenureProperty/Tenure}). */
  static List<Element> grandChildren(Element parent, String wrapper, String item) {
    List<Element> out = new ArrayList<>();
    for (Element w : children(parent, wrapper)) out.addAll(children(w, item));
    return out;
  }

  /** The text of the named child; NULL when absent or blank (legacy bound blank strings as NULL). */
  static String text(Element parent, String localName) {
    Element e = child(parent, localName);
    if (e == null) return null;
    String s = e.getTextContent();
    return s == null || s.isBlank() ? null : s;
  }

  static Long longValue(Element parent, String localName) {
    String s = text(parent, localName);
    if (s == null) return null;
    try {
      return Long.valueOf(s.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static BigDecimal decimal(Element parent, String localName) {
    String s = text(parent, localName);
    if (s == null) return null;
    try {
      return new BigDecimal(s.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static LocalDate date(Element parent, String localName) {
    String s = text(parent, localName);
    if (s == null) return null;
    String t = s.trim();
    try {
      // DateUtils parsed yyyy-MM-dd with a ParsePosition: trailing text (e.g. a time zone) is ignored.
      return LocalDate.parse(t.length() > 10 ? t.substring(0, 10) : t);
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * {@code toBoolean} then {@code DAOStoredProcedure.setBoolean(int, Boolean)}: {@code "1"} or {@code "true"} (any
   * case) is {@code 'Y'}, anything else non-blank {@code 'N'}, absent NULL.
   */
  static String yesNo(Element parent, String localName) {
    String s = text(parent, localName);
    if (s == null) return null;
    String t = s.trim();
    return "1".equals(t) || "true".equalsIgnoreCase(t) ? "Y" : "N";
  }

  /** The element's local name (DOM level 1 nodes have none: fall back to the qualified name without prefix). */
  static String local(Element e) {
    String n = e.getLocalName();
    if (n != null) return n;
    String q = e.getNodeName();
    int i = q.indexOf(':');
    return i < 0 ? q : q.substring(i + 1);
  }
}
