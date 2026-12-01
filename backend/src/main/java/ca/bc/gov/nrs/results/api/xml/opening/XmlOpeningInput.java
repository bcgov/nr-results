package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.child;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.children;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.date;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.decimal;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.grandChildren;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.longValue;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.text;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningDom.yesNo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.w3c.dom.Element;

/**
 * The opening-level values of one {@code rst:Opening}, as the legacy extractors handed them to the PL/SQL
 * (docs/legacy/esf-submissions.md §2.3, §5 "valid_opening" and "accumulate_*" parameter tables;
 * {@code OpeningExtractor}, {@code OpeningDefinitionExtractor}, {@code TenureExtractor},
 * {@code OpeningAmalgamationCandidateExtractor}, {@code SubmissionDAO}).
 *
 * @param keys       the opening key group
 * @param definition {@code definedBy/OpeningDefinition}, or null
 * @param hasItems   at least one {@code openingItem} (disturbance, activity, polygon or milestone) is present
 */
record XmlOpeningInput(Keys keys, Definition definition, boolean hasItems) {

  /**
   * {@code OpeningExtractor.getOpeningKeyGroup}. The opening number key exists only when the grid is not blank, the
   * timber mark key only with a mark, the tenure key only with a licence. Legacy kept ONE {@code cutBlock} field for
   * both keys, so when both are present the last {@code cutblock} parsed (the tenure key's, which follows the timber
   * mark key in the schema) is used by both (§2.3 "Java extraction quirk"): rule 177 cannot fire then (kept).
   */
  record Keys(
      NumberKey openingNumberKey,
      String timberMark,
      String tmCutBlockId,
      String forestFileId,
      String cuttingPermitId,
      String cutBlockId,
      Long openingId) {}

  /** {@code openingNumberKey}: grid, letter, square, quad, sub-quad and number as submitted. */
  record NumberKey(String grid, String letter, String square, String quad, String subQuad, String openingNumber) {}

  /** {@code OpeningDefinition}: the accumulate_opening parameters (§5), plus its tenures and candidates. */
  record Definition(
      Element element,
      String actionCode,
      String previousStandType,
      String previousSpecies1Code,
      String previousSpecies2Code,
      String previousAgeClassCode,
      String previousHeightClassCode,
      String previousStockClassCode,
      String previousSiteIndex,
      String previousSiteIndexSource,
      BigDecimal openingGrossArea,
      BigDecimal maxAllowPermAccessPct,
      String sitePlanExemption,
      String openingCategoryCode,
      String openingLocationName,
      String licenseeId,
      String captureMethodCode,
      String dataSourceCode,
      LocalDate observationDate,
      String dataQualityComment,
      List<TenureIn> tenures,
      List<CandidateIn> candidates,
      int standardsCount) {}

  /** {@code Tenure}: tenure key and prime licence indicator ('Y'/'N'). */
  record TenureIn(String forestFileId, String cuttingPermitId, String cutBlockId, String primeLicenceInd) {}

  /** {@code OpeningAmalgamationCandidate}: optional tenure key, optional opening id, primary indicator ('Y'/'N'). */
  record CandidateIn(Long openingId, String forestFileId, String cuttingPermitId, String cutBlockId,
      String primaryOpeningInd) {}

  static XmlOpeningInput parse(Element opening) {
    Element nk = child(opening, "openingNumberKey");
    NumberKey numberKey = null;
    if (nk != null && text(nk, "mapsheetGrid") != null) {
      numberKey = new NumberKey(text(nk, "mapsheetGrid"), text(nk, "mapsheetLetter"), text(nk, "mapsheetSquare"),
          text(nk, "mapsheetQuad"), text(nk, "mapsheetSubQuad"), text(nk, "openingNumber"));
    }
    Element tm = child(opening, "timberMarkKey");
    Element tk = child(opening, "tenureKey");
    // The shared cutBlock field: the last cutblock parsed wins.
    String sharedBlock = tk != null ? text(tk, "cutblock") : tm != null ? text(tm, "cutblock") : null;
    String mark = tm == null ? null : text(tm, "timberMark");
    String licence = tk == null ? null : text(tk, "licenceNumber");
    Keys keys = new Keys(numberKey,
        mark,
        mark == null ? null : sharedBlock,
        licence,
        licence == null ? null : text(tk, "cuttingPermitID"),
        licence == null ? null : sharedBlock,
        longValue(opening, "openingID"));

    Element def = child(child(opening, "definedBy"), "OpeningDefinition");
    Definition d = def == null ? null : definition(def);

    boolean items = false;
    for (Element item : children(opening, "openingItem")) {
      for (org.w3c.dom.Node n = item.getFirstChild(); n != null; n = n.getNextSibling()) {
        if (n instanceof Element) items = true;
      }
    }
    return new XmlOpeningInput(keys, d, items);
  }

  private static Definition definition(Element def) {
    Element meta = child(def, "spatialMetaData");
    List<TenureIn> tenures = grandChildren(def, "tenureProperty", "Tenure").stream().map(t -> {
      Element k = child(t, "tenureKey");
      return new TenureIn(text(k, "licenceNumber"), text(k, "cuttingPermitID"), text(k, "cutblock"),
          yesNo(t, "primeLicenceIndicator"));
    }).toList();
    List<CandidateIn> candidates = grandChildren(def, "openingAmalgamationList", "OpeningAmalgamationCandidate")
        .stream().map(c -> {
          Element k = child(c, "tenureKey");
          String primary = yesNo(c, "primaryOpeningIndicator");
          // OpeningAmalgamationCandidateExtractor: an absent indicator is false.
          return new CandidateIn(longValue(c, "openingID"), text(k, "licenceNumber"), text(k, "cuttingPermitID"),
              text(k, "cutblock"), primary == null ? "N" : primary);
        }).toList();
    BigDecimal siteIndex = decimal(def, "previousSiteIndex");
    return new Definition(def,
        text(def, "actionCode"),
        text(def, "previousStandType"),
        text(def, "previousSpecies1Code"),
        text(def, "previousSpecies2Code"),
        text(def, "previousAgeClassCode"),
        text(def, "previousHeightClassCode"),
        text(def, "previousStockClassCode"),
        siteIndex == null ? null : siteIndex.toBigInteger().toString(),
        text(def, "previousSiteIndexSource"),
        decimal(def, "openingGrossArea"),
        decimal(def, "maximumAllowablePermanentAccessPercentage"),
        text(def, "sitePlanExemption"),
        text(def, "openingCategoryCode"),
        text(def, "openingLocationName"),
        text(def, "licenseeID"),
        text(meta, "captureMethodCode"),
        text(meta, "dataSourceCode"),
        date(meta, "observationDate"),
        text(meta, "dataQualityComment"),
        tenures,
        candidates,
        grandChildren(def, "standardsProperty", "Standards").size());
  }
}
