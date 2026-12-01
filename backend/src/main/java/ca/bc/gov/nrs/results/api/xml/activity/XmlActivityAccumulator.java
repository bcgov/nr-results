package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.bool;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.child;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.date;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.number;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.text;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.upper;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.yn;

import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.AtuKey;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * {@code RESULTS_XML_SUBMISSION.ACCUMULATE_DISTURBANCE}, {@code ACCUMULATE_SILVICULTURE} and {@code ACCUMULATE_PLANT}
 * (PROD, with the CBST indicator) into {@link XmlActivityState} (docs/legacy/esf-submissions.md §6 and "Risky or
 * surprising behaviour" 7-11), with the agent's parameter mapping ({@code SubmissionDAO.accumulateDisturbance /
 * Activity / PlantingStock}, {@code OpeningCOP.accumulate}). Kept from legacy:
 * <ul>
 *   <li>action codes compared case-sensitively before the {@code UPPER} of the insert;</li>
 *   <li>an all-digit licensee id that matches no licensee is tried as the ATU id (any base, even for a disturbance)
 *       and replaced by that ATU's real licensee id;</li>
 *   <li>the fuzzy update fallbacks (disturbance: completion date + area; activity: base, technique or NULL, method
 *       or NULL); no match or an ambiguous one leaves the id NULL for the validation (207 / 208 / 209 / 210);</li>
 *   <li>a disturbance with an action other than I / U gets no id; an activity with any action other than U gets a
 *       new {@code ATU_SEQ} id;</li>
 *   <li>disturbance: {@code results_ind} always 'Y', technique NULL, CP {@code ' '} with a licence and no CP;</li>
 *   <li>seedlot {@code UPPER(LPAD(lot, 5, '0'))} (longer values truncated to 5); the CBST indicator defaults to true
 *       when absent (agent fix #15).</li>
 * </ul>
 * No DB-error validations are reproduced: the XSD bounds every value the temp columns would have rejected.
 */
@Component
public class XmlActivityAccumulator {

  /** {@code RESULTS_CONSTANTS}: disturbance / silviculture action codes (case-sensitive). */
  static final String ACTION_INSERT = "I";
  static final String ACTION_UPDATE = "U";

  private final XmlActivityDao dao;
  private final XmlGeometryReader geometryReader;

  public XmlActivityAccumulator(XmlActivityDao dao, XmlGeometryReader geometryReader) {
    this.dao = dao;
    this.geometryReader = geometryReader;
  }

  /** Each {@code Disturbance} of the opening, in document order. */
  void disturbances(XmlOpeningWork w, XmlActivityState s) {
    for (Element d : XmlActivityDom.items(w.opening(), "Disturbance")) {
      s.silvic.add(disturbance(w, d, s.silvic.size()));
    }
  }

  /** Each {@code SilviculturalActivity}, each followed by its planting stock. */
  void activities(XmlOpeningWork w, XmlActivityState s) {
    for (Element a : XmlActivityDom.items(w.opening(), "SilviculturalActivity")) {
      SilvicRow row = activity(w, a, s.silvic.size());
      s.silvic.add(row);
      long atuId = row.activityTreatmentUnitId() == null ? 0L : row.activityTreatmentUnitId();
      for (Element ps : XmlActivityDom.path(a, "plantingStockProperty/PlantingStock")) {
        s.plants.add(plant(atuId, ps, w.submission().submittedBy()));
      }
    }
  }

  /** {@code ACCUMULATE_DISTURBANCE} (XS 2219-2422). */
  SilvicRow disturbance(XmlOpeningWork w, Element d, int seq) {
    long openingId = openingId(w);
    Element tenure = child(d, "tenureKey");
    String file = tenure == null ? null : text(tenure, "licenceNumber");
    String cp = tenure == null ? null : text(tenure, "cuttingPermitID");
    String block = tenure == null ? null : text(tenure, "cutblock");
    String action = text(d, "actionCode");
    String licensee = text(d, "licenseeID");
    java.time.LocalDate completion = date(d, "disturbanceCompleteDate");
    BigDecimal gross = number(d, "grossArea");

    Long atuId = null;
    Long revision = null;
    if (ACTION_UPDATE.equals(action)) {
      List<AtuKey> byLicensee = dao.atusByLicensee(openingId, licensee, true);
      if (!byLicensee.isEmpty()) {
        AtuKey last = byLicensee.get(byLicensee.size() - 1);
        atuId = last.id();
        revision = last.revisionCount();
      }
      if (atuId == null && allDigits(licensee)) {
        for (AtuKey k : byId(openingId, licensee)) {
          atuId = k.id();
          revision = k.revisionCount();
          licensee = k.licenseeId();
        }
      }
      if (atuId == null) {
        List<AtuKey> fallback = dao.disturbanceFallback(openingId, completion, gross);
        if (fallback.size() == 1) {
          atuId = fallback.get(0).id();
          revision = fallback.get(0).revisionCount();
        }
      }
    } else if (ACTION_INSERT.equals(action)) {
      atuId = dao.nextAtuId();
      revision = 1L;
    }

    String fileUpper = upper(file);
    String cpValue = file != null ? (cp == null ? " " : upper(cp)) : upper(cp);
    XmlGeometryValue geometry = geometryReader.read(d, "Disturbance", w).orElse(null);
    Boolean completed = bool(d, "harvestCompleteOnCutBlock");
    String completedInd = completed == null ? "N" : yn(completed);
    return new SilvicRow(seq, false, licensee, atuId, openingId, w.submission().adminDistrictNo(), "DN", null, null,
        date(d, "disturbanceStartDate"), completion, null, null, null, null, null, "Y", gross, null, upper(action),
        w.submission().submissionId(), w.submission().submittedBy(), revision, fileUpper, cpValue, upper(block),
        upper(d, "disturbanceCode"), upper(d, "silviculturalSystem"), upper(d, "silviculturalVariant"),
        upper(d, "silviculturalCutPhase"), completedInd, geometry, area(geometry), XmlActivityDom.meta(d));
  }

  /** {@code ACCUMULATE_SILVICULTURE} (XS 2430-2624). */
  SilvicRow activity(XmlOpeningWork w, Element a, int seq) {
    long openingId = openingId(w);
    String action = text(a, "actionCode");
    String licensee = text(a, "licenseeID");
    String base = text(a, "activityBase");
    String technique = text(a, "activityTechnique");
    String method = text(a, "activityMethod");

    Long atuId = null;
    Long revision = null;
    if (ACTION_UPDATE.equals(action)) {
      if (licensee != null) {
        List<AtuKey> byLicensee = dao.atusByLicensee(openingId, licensee, false);
        if (!byLicensee.isEmpty()) {
          AtuKey last = byLicensee.get(byLicensee.size() - 1);
          atuId = last.id();
          revision = last.revisionCount();
        }
        if (atuId == null && allDigits(licensee)) {
          for (AtuKey k : byId(openingId, licensee)) {
            atuId = k.id();
            revision = k.revisionCount();
            licensee = k.licenseeId();
          }
        }
      }
      if (atuId == null) {
        List<AtuKey> fallback = dao.silvicultureFallback(openingId, upper(base), upper(technique), upper(method));
        if (fallback.size() == 1) {
          atuId = fallback.get(0).id();
          revision = fallback.get(0).revisionCount();
        }
      }
    } else {
      atuId = dao.nextAtuId();
      revision = 1L;
    }

    String resultsInd = upper(yn(bool(a, "actualDateIndicator")));
    XmlGeometryValue geometry = geometryReader.read(a, "Activity", w).orElse(null);
    return new SilvicRow(seq, true, licensee, atuId, openingId, w.submission().adminDistrictNo(), upper(base),
        upper(technique), upper(method), null, date(a, "activityDate"), upper(a, "objective1"),
        upper(a, "objective2"), upper(a, "objective3"), upper(a, "fundingSource"), text(a, "fundingProject"),
        resultsInd == null ? "Y" : resultsInd, number(a, "netAreaTreated"), number(a, "activityCost"),
        upper(action), w.submission().submissionId(), w.submission().submittedBy(), revision, null, null, null, null,
        null, null, null, null, geometry, area(geometry), XmlActivityDom.meta(a));
  }

  /** {@code ACCUMULATE_PLANT} (PROD 2632-2690); the revision lookup is dead code (never inserted). */
  static PlantRow plant(long atuId, Element ps, String submittedBy) {
    Boolean cbst = bool(ps, "climateBasedSeedTransferInd");
    return new PlantRow(atuId, lpad5(text(ps, "seedlot-Veglot")), upper(ps, "species"), number(ps, "numberPlanted"),
        number(ps, "excessOfTransferLimit"), yn(cbst == null ? Boolean.TRUE : cbst), submittedBy);
  }

  /** {@code UPPER(TO_CHAR(LPAD(lot, 5, '0')))}: left-padded with zeros, or cut to the first 5 characters. */
  static String lpad5(String lot) {
    if (lot == null) return null;
    String v = lot.length() >= 5 ? lot.substring(0, 5) : "0".repeat(5 - lot.length()) + lot;
    return v.toUpperCase(Locale.ROOT);
  }

  /** {@code TRIM(TRANSLATE(id,'1234567890 ','          ~')) IS NULL}: NULL or digits only. */
  static boolean allDigits(String id) {
    if (id == null) return true;
    for (int i = 0; i < id.length(); i++) {
      char c = id.charAt(i);
      if (c < '0' || c > '9') return false;
    }
    return true;
  }

  /** {@code atuid_cur} ({@code TO_NUMBER(NULL)} finds nothing). */
  private List<AtuKey> byId(long openingId, String licensee) {
    if (licensee == null || licensee.isEmpty()) return List.of();
    return dao.atuInOpening(openingId, new BigDecimal(licensee));
  }

  private BigDecimal area(XmlGeometryValue g) {
    return g == null ? null : dao.featureArea1(g);
  }

  static long openingId(XmlOpeningWork w) {
    return w.openingId == null ? 0L : w.openingId;
  }
}
