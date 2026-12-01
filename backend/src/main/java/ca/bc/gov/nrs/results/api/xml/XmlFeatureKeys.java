package ca.bc.gov.nrs.results.api.xml;

import org.w3c.dom.Element;

/**
 * Legacy {@code model.xml.ErrorKeyGenerator} (nr-resultsvc): the text that names an opening in the status message
 * ({@code ResultsStatusAgent.buildOpeningStatusMessage}, docs/legacy/esf-submissions.md §3.5) and the
 * {@code Value:} of a spatial validation error ({@code OpeningProcessor.formatSpatialError}, §2.5).
 *
 * <p>Fixed legacy defect (§14.3): the extractor shared one {@code cutBlock} field between {@code timberMarkKey} and
 * {@code tenureKey}, so the last one parsed showed in both; each key now shows its own.
 */
public final class XmlFeatureKeys {

  /** Legacy {@code NullConstants.INT}: an absent int field (e.g. siteIndex) printed as this number. */
  static final String NULL_INT = String.valueOf(Integer.MIN_VALUE);

  private XmlFeatureKeys() {}

  /**
   * {@code getKey(ForestOpening)}: {@code Opening ID: <id> / OPN #: ... / Lic: .. CP: .. Blk: .. / TM: .. Blk: ..}.
   *
   * @param opening    the {@code rst:Opening}
   * @param resolvedId the id VALID_OPENING resolved (null or 0: the submitted {@code openingID}, else blank)
   */
  public static String opening(Element opening, Long resolvedId) {
    String id;
    if (resolvedId != null && resolvedId != 0) {
      id = String.valueOf(resolvedId);
    } else {
      String submitted = XmlNs.text(opening, "openingID");
      id = submitted == null || "0".equals(submitted) ? "" : submitted;
    }
    return "Opening ID: " + id + " / " + openingNumber(XmlNs.child(opening, XmlNs.RST, "openingNumberKey"))
        + " / " + tenure(XmlNs.child(opening, XmlNs.RST, "tenureKey"))
        + " / " + timberMark(XmlNs.child(opening, XmlNs.RST, "timberMarkKey"));
  }

  /** {@code formatOpeningNumberKey}: MessageFormat {@code "OPN #: {0}{1} {2} {3}.{4}-{5}"} (null printed "null"). */
  static String openingNumber(Element key) {
    if (key == null) return "OPN #: ";
    return "OPN #: " + XmlNs.text(key, "mapsheetGrid") + XmlNs.text(key, "mapsheetLetter") + " "
        + XmlNs.text(key, "mapsheetSquare") + " " + nz(XmlNs.text(key, "mapsheetQuad")) + "."
        + nz(XmlNs.text(key, "mapsheetSubQuad")) + "-" + nz(XmlNs.text(key, "openingNumber"));
  }

  static String tenure(Element key) {
    if (key == null) return "Lic: CP: Blk:";
    return "Lic: " + XmlNs.text(key, "licenceNumber") + " CP: " + nz(XmlNs.text(key, "cuttingPermitID"))
        + " Blk: " + XmlNs.text(key, "cutblock");
  }

  static String timberMark(Element key) {
    if (key == null) return "TM:  Blk:";
    return "TM: " + XmlNs.text(key, "timberMark") + " Blk: " + XmlNs.text(key, "cutblock");
  }

  /** {@code getKey(Disturbance)}; dates {@code yyyy-MM-dd}, blank when absent. */
  public static String disturbance(Element d) {
    return "Disturbance from " + nz(XmlNs.text(d, "disturbanceStartDate")) + " to "
        + nz(XmlNs.text(d, "disturbanceCompleteDate"));
  }

  /** {@code getKey(SilviculturalActivity)}. */
  public static String activity(Element a) {
    return "SilviculturalActivity started on " + nz(XmlNs.text(a, "activityDate"));
  }

  /** {@code getKey(ForestCoverPolygon)}: an absent siteIndex printed legacy's null int. */
  public static String forestCoverPolygon(Element p) {
    String si = XmlNs.text(p, "siteIndex");
    String shown;
    try {
      shown = si == null ? NULL_INT : String.valueOf(Integer.parseInt(si));
    } catch (NumberFormatException e) {
      shown = NULL_INT; // legacy: unparseable numbers became the null constant (§2.4)
    }
    return "ForestCoverPolygon for site " + shown;
  }

  /** {@code getKey(MilestoneDeclaration)}. */
  public static String milestone(Element m) {
    return "MilestoneDeclaration on " + nz(XmlNs.text(m, "declarationDate"));
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
