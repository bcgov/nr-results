package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.number;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.text;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.upper;

import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.MilestoneRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.TenureRow;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.w3c.dom.Element;

/**
 * The opening-level temp rows the activity and forest cover rules read but other areas accumulate
 * ({@code RESULTS_ACCUMU_OPENING_TEMP}, {@code _STANDARDS_TEMP}, {@code _TENURE_TEMP}, {@code _MILESTONE_TEMP}),
 * re-derived from the {@code rst:Opening} exactly as the accumulate procedures stored the columns used here
 * (docs/legacy/esf-submissions.md §5 accumulate_opening / accumulate_tenure, §6 ACCUMULATE_STANDARDS / _MILESTONE).
 * The {@link XmlOpeningWork} contract carries none of these values, so reading the DOM keeps this area independent of
 * the other areas' private state.
 */
final class XmlActivityOpening {

  private XmlActivityOpening() {}

  /** {@code RESULTS_ACCUMU_OPENING_TEMP} has a row: the agent accumulated the opening only with a definition. */
  static boolean definitionPresent(XmlOpeningWork w) {
    return XmlActivityDom.definition(w.opening()) != null;
  }

  /** {@code RESULTS_ACCUMU_OPENING_TEMP.opening_gross_area} (as submitted), NULL without a definition. */
  static BigDecimal submittedGrossArea(XmlOpeningWork w) {
    Element def = XmlActivityDom.definition(w.opening());
    return def == null ? null : number(def, "openingGrossArea");
  }

  /** {@code c_sub_nar}: {@code SUM(net_area)} of the submitted standards units (NULL when none has one). */
  static BigDecimal submittedNetArea(XmlOpeningWork w) {
    Element def = XmlActivityDom.definition(w.opening());
    if (def == null) return null;
    BigDecimal sum = null;
    for (Element su : XmlActivityDom.path(def, "standardsProperty/Standards")) {
      BigDecimal n = number(su, "netArea");
      if (n != null) sum = sum == null ? n : sum.add(n);
    }
    return sum;
  }

  /**
   * {@code get_opening_id} found an opening in the temp tables (opening, disturbances, activities, polygons or
   * milestones); otherwise {@code v_opening_id = 0} and no process step ran (C.2 step 2).
   */
  static boolean anyAccumulated(XmlOpeningWork w) {
    if (w.openingId == null || w.openingId == 0) return false;
    if (definitionPresent(w)) return true;
    for (String f : List.of("Disturbance", "SilviculturalActivity", "ForestCoverPolygon", "MilestoneDeclaration")) {
      if (!XmlActivityDom.items(w.opening(), f).isEmpty()) return true;
    }
    return false;
  }

  /** {@code ACCUMULATE_TENURE} for each {@code Tenure} of the definition (keys normalised, timber mark looked up). */
  static List<TenureRow> tenures(XmlOpeningWork w, XmlActivityDao dao) {
    List<TenureRow> out = new ArrayList<>();
    Element def = XmlActivityDom.definition(w.opening());
    if (def == null) return out;
    long openingId = XmlActivityAccumulator.openingId(w);
    for (Element t : XmlActivityDom.path(def, "tenureProperty/Tenure")) {
      Element key = XmlActivityDom.child(t, "tenureKey");
      String lic = key == null ? null : upper(text(key, "licenceNumber"));
      String cp = key == null ? null : upper(text(key, "cuttingPermitID"));
      String block = key == null ? null : upper(text(key, "cutblock"));
      if (lic != null && cp == null) cp = " ";
      out.add(new TenureRow(openingId, lic, cp, block, dao.tenureTimberMark(lic, block, cp)));
    }
    return out;
  }

  /** {@code ACCUMULATE_MILESTONE} rows (SU and type upper case), for {@code VALIDATE_MILESTONE}. */
  static List<MilestoneRow> milestones(XmlOpeningWork w) {
    long openingId = XmlActivityAccumulator.openingId(w);
    List<MilestoneRow> out = new ArrayList<>();
    for (Element m : XmlActivityDom.items(w.opening(), "MilestoneDeclaration")) {
      out.add(new MilestoneRow(upper(m, "standardsUnitID"), upper(m, "milestoneType"), openingId,
          XmlActivityDom.date(m, "declarationDate")));
    }
    return out;
  }
}
