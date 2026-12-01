package ca.bc.gov.nrs.results.api.xml.activity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Reads the {@code rst:Opening} DOM the way the legacy agent's extractors did (docs/legacy/esf-submissions.md §2.4):
 * values by element local name (case-insensitive, {@code -} ignored), unknown elements ignored, text trimmed with an
 * empty value as NULL (Oracle), numbers that do not parse as NULL, dates {@code yyyy-MM-dd} (trailing text ignored),
 * booleans {@code "1"} / {@code "true"} true, anything else non-blank false. The upload is XSD-valid before it gets
 * here, so these coercions only matter at the edges.
 */
final class XmlActivityDom {

  private XmlActivityDom() {}

  /** {@code <opening>/openingItem/<feature>} in document order (the agent's per-type arrays). */
  static List<Element> items(Element opening, String feature) {
    List<Element> out = new ArrayList<>();
    for (Element item : children(opening, "openingItem")) out.addAll(children(item, feature));
    return out;
  }

  /** {@code <opening>/definedBy/OpeningDefinition}, or null. */
  static Element definition(Element opening) {
    Element by = child(opening, "definedBy");
    return by == null ? null : child(by, "OpeningDefinition");
  }

  /** The direct children with this local name. */
  static List<Element> children(Element parent, String name) {
    List<Element> out = new ArrayList<>();
    if (parent == null) return out;
    String want = key(name);
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && want.equals(key(localName(e)))) out.add(e);
    }
    return out;
  }

  /** The first direct child with this local name, or null. */
  static Element child(Element parent, String name) {
    List<Element> c = children(parent, name);
    return c.isEmpty() ? null : c.get(0);
  }

  /** A path of children ({@code a/b/c}): every match at the last step. */
  static List<Element> path(Element parent, String path) {
    List<Element> current = List.of(parent);
    for (String step : path.split("/")) {
      List<Element> next = new ArrayList<>();
      for (Element e : current) next.addAll(children(e, step));
      current = next;
    }
    return current;
  }

  /** Trimmed text of the child, NULL when absent or empty. */
  static String text(Element parent, String name) {
    Element c = child(parent, name);
    if (c == null) return null;
    String t = c.getTextContent();
    if (t == null) return null;
    t = t.trim();
    return t.isEmpty() ? null : t;
  }

  /** {@code UPPER(text)}. */
  static String upper(Element parent, String name) {
    return upper(text(parent, name));
  }

  static String upper(String s) {
    return s == null ? null : s.toUpperCase(Locale.ROOT);
  }

  /** A number, NULL when absent or not a number (legacy {@code NullConstants}). */
  static BigDecimal number(Element parent, String name) {
    String t = text(parent, name);
    if (t == null) return null;
    try {
      return new BigDecimal(t);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** An integer (e.g. a {@code gYear}), NULL when absent or not an integer. */
  static Integer integer(Element parent, String name) {
    String t = text(parent, name);
    if (t == null) return null;
    try {
      return Integer.valueOf(t);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** {@code yyyy-MM-dd} (an {@code xs:date} time zone suffix is ignored, as SimpleDateFormat with a ParsePosition). */
  static LocalDate date(Element parent, String name) {
    String t = text(parent, name);
    if (t == null || t.length() < 10) return null;
    try {
      return LocalDate.parse(t.substring(0, 10));
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** {@code toBoolean}: NULL when absent. */
  static Boolean bool(Element parent, String name) {
    String t = text(parent, name);
    if (t == null) return null;
    return "1".equals(t) || "true".equalsIgnoreCase(t);
  }

  /** {@code DAOStoredProcedure.setBoolean}: {@code 'Y'}, {@code 'N'} or NULL. */
  static String yn(Boolean b) {
    return b == null ? null : (b ? "Y" : "N");
  }

  /** The feature's {@code mof:spatialMetaData} (all NULL when absent). */
  static XmlActivityRows.SpatialMeta meta(Element feature) {
    Element m = child(feature, "spatialMetaData");
    if (m == null) return XmlActivityRows.SpatialMeta.NONE;
    return new XmlActivityRows.SpatialMeta(text(m, "captureMethodCode"), text(m, "dataSourceCode"),
        date(m, "observationDate"), text(m, "dataQualityComment"));
  }

  private static String localName(Element e) {
    String n = e.getLocalName();
    if (n == null) {
      n = e.getNodeName();
      int colon = n.indexOf(':');
      if (colon >= 0) n = n.substring(colon + 1);
    }
    return n;
  }

  /** Legacy {@code ResultsExtractor}: names compared case-insensitively with {@code -} stripped. */
  private static String key(String name) {
    return name.replace("-", "").toLowerCase(Locale.ROOT);
  }
}
