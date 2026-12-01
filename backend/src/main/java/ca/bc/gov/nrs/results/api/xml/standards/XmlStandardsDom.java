package ca.bc.gov.nrs.results.api.xml.standards;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Reads the standards and milestone features of one {@code rst:Opening} the way the legacy agent's extractors did
 * (docs/legacy/esf-submissions.md §2.3 "Standards", "MilestoneDeclaration", §2.4 Java value coercion): child
 * elements matched by local name (case-insensitive), numbers that fail to parse are NULL, dates are
 * {@code yyyy-MM-dd} with trailing text ignored, booleans are {@code "1"}/{@code "true"} true and any other
 * non-blank value false, an empty value is NULL (Oracle {@code ''}).
 */
final class XmlStandardsDom {

  private XmlStandardsDom() {}

  /** {@code mof:spatialMetaData} (all NULL when absent, {@code DAO}:465-475). */
  record Meta(String captureMethodCode, String dataSourceCode, LocalDate observationDate, String dataQualityComment) {
    static final Meta NONE = new Meta(null, null, null, null);
  }

  /** {@code StandardLayerSpecies}; {@code preferredInd} 'Y' / 'N' (see {@link #species}). */
  record SpeciesXml(String speciesCode, BigDecimal minHeight, String preferredInd) {}

  /** {@code StandardLayer} (§6 ACCUMULATE_STANDARDS_LAYER parameter table). */
  record LayerXml(String stockingLayerCode, BigDecimal wellSpaced, BigDecimal minPrefWellSpaced,
      BigDecimal residualBasalArea, BigDecimal minHorizontalDistance, BigDecimal minPostSpacing,
      BigDecimal maxPostSpacing, BigDecimal minStockingStandard, BigDecimal maxConifer,
      BigDecimal heightRelativeToComp, String heightRelativeToCompCode, List<SpeciesXml> species) {}

  /** {@code StandardsAmendment}: the rationale, its {@code RegenObjective} (null values when absent) and layers. */
  record AmendmentXml(String rationale, Integer regenOffset, String regenObligationInd, Integer earlyOffset,
      Integer lateOffset, List<LayerXml> layers) {}

  /** {@code Standards} (one SU). */
  record StandardsXml(Element element, String standardsUnitId, BigDecimal netArea, String bgcZone,
      String bgcSubzone, String bgcVariant, String bgcPhase, String bgcSiteSeries, String bgcSiteType,
      String bgcSeral, BigDecimal maxSoil, Long standardsRegimeId, Meta meta, AmendmentXml amendment) {}

  /** {@code MilestoneDeclaration}; {@code extentFeasibleDeclaredInd} Y / N / NULL ({@code DAO}:413). */
  record MilestoneXml(String standardsUnitId, String milestoneType, LocalDate declarationDate, String comment,
      String extentFeasibleDeclaredInd) {}

  /** {@code rst:definedBy/rst:OpeningDefinition}, or null. */
  static Element definition(Element opening) {
    Element definedBy = child(opening, "definedBy");
    return definedBy == null ? null : child(definedBy, "OpeningDefinition");
  }

  /** Every {@code standardsProperty/Standards} of the definition, in document order. */
  static List<StandardsXml> standards(Element definition) {
    List<StandardsXml> out = new ArrayList<>();
    if (definition == null) return out;
    for (Element prop : children(definition, "standardsProperty")) {
      for (Element s : children(prop, "Standards")) {
        out.add(standardsOf(s));
      }
    }
    return out;
  }

  static StandardsXml standardsOf(Element s) {
    Element amendmentProp = child(s, "standardsAmendmentProperty");
    Element amendment = amendmentProp == null ? null : child(amendmentProp, "StandardsAmendment");
    return new StandardsXml(s, text(s, "standardsUnitID"), decimal(s, "netArea"), text(s, "bgcZone"),
        text(s, "bgcSubzone"), text(s, "bgcVariant"), text(s, "bgcPhase"), text(s, "bgcSiteSeries"),
        text(s, "bgcSiteType"), text(s, "bgcSeral"), decimal(s, "maximumAllowableSoilDisturbancePercentage"),
        longValue(s, "standardsRegimeID"), meta(s), amendment == null ? null : amendment(amendment));
  }

  private static AmendmentXml amendment(Element a) {
    Element objProp = child(a, "regenObjectivesProperty");
    Element obj = objProp == null ? null : child(objProp, "RegenObjective");
    List<LayerXml> layers = new ArrayList<>();
    for (Element list : children(a, "standardLayerList")) {
      for (Element l : children(list, "StandardLayer")) layers.add(layer(l));
    }
    if (obj == null) {
      return new AmendmentXml(text(a, "standardsAmendmentRationale"), null, null, null, null, layers);
    }
    return new AmendmentXml(text(a, "standardsAmendmentRationale"), integer(obj, "regenOffset"),
        yn(bool(obj, "regenObligationInd")), integer(obj, "earlyOffset"), integer(obj, "lateOffset"), layers);
  }

  private static LayerXml layer(Element l) {
    List<SpeciesXml> species = new ArrayList<>();
    for (Element list : children(l, "standardLayerSpeciesList")) {
      for (Element sp : children(list, "StandardLayerSpecies")) species.add(species(sp));
    }
    return new LayerXml(text(l, "stockingLayerCode"), decimal(l, "wellSpaced"), decimal(l, "minPrefWellSpaced"),
        decimal(l, "residualBasalArea"), decimal(l, "minHorizontalDistance"), decimal(l, "minPostSpacing"),
        decimal(l, "maxPostSpacing"), decimal(l, "minStockingStandard"), decimal(l, "maxConifer"),
        decimal(l, "heightRelativeToComp"), text(l, "heightRelativeToCompCode"), species);
  }

  /**
   * {@code StandardsLayerSpeciesExtractor} passed {@code toBoolean(preferredSpeciesInd).booleanValue()}: an absent
   * indicator threw a NullPointerException in the agent (§2.3 "Java bug risk"). Fixed: absent is 'N' (acceptable),
   * the value an unrecognised indicator already had.
   */
  private static SpeciesXml species(Element sp) {
    Boolean preferred = bool(sp, "preferredSpeciesInd");
    return new SpeciesXml(text(sp, "speciesCode"), decimal(sp, "minHeight"),
        preferred != null && preferred ? "Y" : "N");
  }

  private static Meta meta(Element feature) {
    Element m = child(feature, "spatialMetaData");
    if (m == null) return Meta.NONE;
    return new Meta(text(m, "captureMethodCode"), text(m, "dataSourceCode"), date(m, "observationDate"),
        text(m, "dataQualityComment"));
  }

  /** Every {@code openingItem/MilestoneDeclaration}, in document order. */
  static List<MilestoneXml> milestones(Element opening) {
    List<MilestoneXml> out = new ArrayList<>();
    for (Element m : items(opening, "MilestoneDeclaration")) {
      out.add(new MilestoneXml(text(m, "standardsUnitID"), text(m, "milestoneType"), date(m, "declarationDate"),
          text(m, "comment"), yn(bool(m, "extentFeasibleDeclaredInd"))));
    }
    return out;
  }

  /** The {@code openingItem} features with this local name. */
  static List<Element> items(Element opening, String feature) {
    List<Element> out = new ArrayList<>();
    for (Element item : children(opening, "openingItem")) {
      out.addAll(children(item, feature));
    }
    return out;
  }

  // ── value coercion (§2.4) ───────────────────────────────────────────

  static Element child(Element parent, String localName) {
    List<Element> c = children(parent, localName);
    return c.isEmpty() ? null : c.get(0);
  }

  static List<Element> children(Element parent, String localName) {
    List<Element> out = new ArrayList<>();
    if (parent == null) return out;
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && localName.equalsIgnoreCase(localName(e))) out.add(e);
    }
    return out;
  }

  private static String localName(Element e) {
    String name = e.getLocalName();
    if (name != null) return name;
    String qName = e.getNodeName();
    int colon = qName.indexOf(':');
    return colon < 0 ? qName : qName.substring(colon + 1);
  }

  /** The element's text; NULL when absent or empty (Oracle stores '' as NULL). */
  static String text(Element parent, String localName) {
    Element e = child(parent, localName);
    if (e == null) return null;
    String t = e.getTextContent();
    return t == null || t.isEmpty() ? null : t;
  }

  static BigDecimal decimal(Element parent, String localName) {
    String t = text(parent, localName);
    if (t == null) return null;
    try {
      return new BigDecimal(t.trim());
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  static Integer integer(Element parent, String localName) {
    BigDecimal d = decimal(parent, localName);
    if (d == null) return null;
    try {
      return d.intValueExact();
    } catch (ArithmeticException ex) {
      return null;
    }
  }

  static Long longValue(Element parent, String localName) {
    BigDecimal d = decimal(parent, localName);
    if (d == null) return null;
    try {
      return d.longValueExact();
    } catch (ArithmeticException ex) {
      return null;
    }
  }

  /** {@code DateUtils.parse(yyyy-MM-dd, ParsePosition)}: trailing text ignored, unparseable is NULL. */
  static LocalDate date(Element parent, String localName) {
    String t = text(parent, localName);
    if (t == null) return null;
    String s = t.trim();
    if (s.length() < 10) return null;
    try {
      return LocalDate.parse(s.substring(0, 10));
    } catch (DateTimeParseException ex) {
      return null;
    }
  }

  /** {@code "1"} / {@code "true"} (any case) true; other non-blank false; blank or absent NULL. */
  static Boolean bool(Element parent, String localName) {
    String t = text(parent, localName);
    if (t == null || t.isBlank()) return null;
    String v = t.trim().toLowerCase(Locale.ROOT);
    return "1".equals(v) || "true".equals(v);
  }

  /** {@code StringUtils.toString(Boolean)} / {@code setBoolean}: 'Y', 'N' or NULL. */
  static String yn(Boolean b) {
    return b == null ? null : b ? "Y" : "N";
  }

  static String upper(String s) {
    return s == null ? null : s.toUpperCase(Locale.ROOT);
  }
}
