package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDom.upper;

import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSu;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDom.AmendmentXml;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDom.LayerXml;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDom.MilestoneXml;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDom.SpeciesXml;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDom.StandardsXml;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.MilestoneRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SppRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * {@code RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS}, {@code _STANDARDS_LAYER}, {@code _STANDARDS_LAYER_SPP} and
 * {@code ACCUMULATE_MILESTONE} (PROD; docs/legacy/esf-submissions.md §6) in the agent's call order
 * ({@code OpeningCOP.accumulateStandards}: each SU, then its layers and their species when it has a
 * {@code StandardsAmendment}). The rows go to {@link XmlStandardsState} instead of the temp tables. Every error is
 * fatal and stops the accumulation at that call (the agent threw on the first non-null error string).
 */
@Component
public class XmlStandardsAccumulator {

  static final String STANDARDS_TEMP = "RESULTS_ACCUMU_STANDARDS_TEMP";
  static final String MILESTONE_TEMP = "RESULTS_ACCUMU_MILESTONE_TEMP";

  private final XmlStandardsDao dao;
  private final XmlStandardsRules rules;
  private final ValidateBgc bgc;
  private final XmlGeometryReader geometry;

  public XmlStandardsAccumulator(XmlStandardsDao dao, XmlStandardsRules rules, ValidateBgc bgc,
      XmlGeometryReader geometry) {
    this.dao = dao;
    this.rules = rules;
    this.bgc = bgc;
    this.geometry = geometry;
  }

  /**
   * Every SU of the {@code OpeningDefinition} (none without one, {@code COP}:155). Fills the shared
   * {@link XmlOpeningWork#ssuIdsByLabel} and {@link XmlOpeningWork#standardsSpatialOnly}.
   *
   * @return false when an error stopped the accumulation
   */
  boolean accumulateStandards(XmlOpeningWork w, XmlStandardsState s) {
    Element definition = XmlStandardsDom.definition(w.opening());
    if (definition == null || w.openingId == null) return true;
    long openingId = w.openingId;
    List<StandardsXml> all = XmlStandardsDom.standards(definition);
    // The agent extracted (and validated) every feature's GML while parsing, before any accumulate call.
    Map<Element, XmlGeometryValue> geometries = new HashMap<>();
    for (StandardsXml x : all) {
      geometry.read(x.element(), "Standards Unit " + XmlStandardsMessages.nz(x.standardsUnitId()), w)
          .ifPresent(g -> geometries.put(x.element(), g));
    }
    for (StandardsXml x : all) {
      SuRow su;
      try {
        su = accumulateStandards(w, s, openingId, x, geometries.get(x.element()));
      } catch (RuntimeException ex) {
        if (!XmlStandardsMessages.handled(ex)) throw ex;
        w.add(XmlStandardsMessages.proLiteral("An " + XmlStandardsMessages.sqlCode(ex) + ","
            + XmlStandardsMessages.sqlErrm(ex) + " error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS"
            + " procedure"));
        return false;
      }
      if (su == null) return false;
      if (x.amendment() != null) {
        for (LayerXml l : x.amendment().layers()) {
          if (!accumulateLayer(w, s, openingId, x.standardsUnitId(), su.ssuId(), l)) return false;
        }
      }
    }
    w.standardsSpatialOnly = rules.standardSpatialOnly(openingId, s);
    return true;
  }

  /**
   * One {@code ACCUMULATE_STANDARDS} call (S:1606-1907): BEC formatting through RESULTS_VALIDATE_BGC (validity
   * ignored), the 303 rationale check for every action code, the SU lookup (amendment SUs first for a
   * prescription amendment, with the derived regen obligation there), new ids from SSU_SEQ / SE_SEQ.
   *
   * @return the row, or null after error 303
   */
  SuRow accumulateStandards(XmlOpeningWork w, XmlStandardsState s, long openingId, StandardsXml x,
      XmlGeometryValue geom) {
    String su = upper(x.standardsUnitId());
    BecFields formatted = formatBec(x);
    AmendmentXml a = x.amendment();
    String rationale = a == null ? null : a.rationale();
    Integer delay = a == null ? null : a.regenOffset();
    String obligation = a == null ? null : a.regenObligationInd();
    Integer early = a == null ? null : a.earlyOffset();
    Integer late = a == null ? null : a.lateOffset();
    if (rationale != null && rationale.length() > 2000) {
      // S:1692-1694: before any insert; insert_errors('results.web.error.rationalCommentsOverlimit').
      w.add(XmlStandardsMessages.proKey("results.web.error.rationalCommentsOverlimit"));
      return null;
    }
    tooLarge(XmlStandardsMessages.tooLarge(STANDARDS_TEMP, "AMENDMENT_RATIONALE_COMMENT", rationale, 2000));
    tooLarge(XmlStandardsMessages.tooLarge(STANDARDS_TEMP, "DATA_QUALITY_COMMENT", x.meta().dataQualityComment(), 255));
    tooLarge(XmlStandardsMessages.tooLarge(STANDARDS_TEMP, "SUBMITTED_BY", w.submission().submittedBy(), 30));

    Optional<ExistingSu> existing;
    String storedObligation;
    if (rules.isPrescriptionAmendment(openingId, w.actionCode)) {
      existing = dao.existingSu(openingId, su, true);
      if (existing.isEmpty()) existing = dao.existingSu(openingId, su, false);
      // S:1724-1733: derived only on this branch.
      storedObligation = upper(obligation);
      if (storedObligation == null) {
        storedObligation = delay != null ? "Y" : early != null || late != null ? "N" : null;
      }
    } else {
      existing = dao.existingSu(openingId, su, false);
      storedObligation = upper(obligation);
    }
    long ssuId = existing.map(ExistingSu::ssuId).orElseGet(dao::nextSsuId);
    long ecologyId = existing.map(ExistingSu::ecologyId).orElseGet(dao::nextEcologyId);

    SuRow row = new SuRow(ssuId, x.standardsRegimeId(), openingId, ecologyId, x.netArea(),
        nul(formatted.bgcZoneCode()), nul(formatted.bgcSubzoneCode()), nul(formatted.bgcVariant()),
        nul(formatted.bgcPhase()), nul(formatted.becSiteSeriesCd()), nul(formatted.becSiteSeriesPhaseCd()),
        nul(formatted.becSeral()), x.maxSoil(), su, delay, storedObligation, early, late, rationale,
        existing.map(ExistingSu::revisionCount).orElse(1L), existing.map(ExistingSu::ecoRevisionCount).orElse(1L),
        geom != null ? "Y" : "N", x.meta().captureMethodCode(), x.meta().dataSourceCode(),
        x.meta().observationDate(), x.meta().dataQualityComment(), geom);
    s.sus.add(row);
    if (su != null) w.ssuIdsByLabel.put(su, ssuId);
    return row;
  }

  /**
   * S:1675-1690: the seven values TRIMmed, then RESULTS_VALIDATE_BGC as an IN OUT formatter: a valid combination
   * comes back in the stored casing; an invalid one stays as trimmed (not upper-cased). Seral and site type are
   * bound in that positional order by the agent, and site type is stored as {@code bec_site_type}.
   */
  BecFields formatBec(StandardsXml x) {
    BecFields in = new BecFields(x.bgcZone(), x.bgcSubzone(), x.bgcVariant(), x.bgcPhase(), x.bgcSiteSeries(),
        x.bgcSiteType(), x.bgcSeral());
    BecFields valid = bgc.validate(in);
    return valid == null ? in : valid;
  }

  /**
   * {@code ACCUMULATE_STANDARDS_LAYER} (S:1916-2074) then, when the layer has a species list,
   * {@code ACCUMULATE_STANDARDS_LAYER_SPP} for each species (S:2083-2197). Both WHEN OTHERS handlers write the same
   * copy-pasted text naming the _SPP procedure without SQLCODE (§6 risk 15, kept).
   */
  boolean accumulateLayer(XmlOpeningWork w, XmlStandardsState s, long openingId, String standardsUnitId, long ssuId,
      LayerXml l) {
    LayerRow layer;
    try {
      boolean amd = rules.isPrescriptionAmendment(openingId, w.actionCode);
      String code = upper(l.stockingLayerCode());
      Optional<long[]> found = amd ? dao.existingLayer(ssuId, code, true) : Optional.empty();
      if (found.isEmpty()) found = dao.existingLayer(ssuId, code, false);
      long layerId = found.map(f -> f[0]).orElseGet(dao::nextLayerId);
      // DAO:538, 547: XML wellSpaced is the target stocking; heightRelativeToCompCode the tree size unit.
      layer = new LayerRow(openingId, upper(standardsUnitId), code, layerId, ssuId, l.wellSpaced(),
          l.residualBasalArea(), l.minHorizontalDistance(), l.minPrefWellSpaced(), l.minPostSpacing(),
          l.minStockingStandard(), l.maxPostSpacing(), l.maxConifer(), l.heightRelativeToComp(),
          upper(l.heightRelativeToCompCode()), found.map(f -> f[1]).orElse(1L));
      s.layers.add(layer);
      for (SpeciesXml sp : l.species()) {
        String spCode = upper(sp.speciesCode());
        String pref = upper(sp.preferredInd());
        Optional<Long> rev = amd ? dao.existingSpeciesRevision(layerId, spCode, pref, true) : Optional.empty();
        if (rev.isEmpty()) rev = dao.existingSpeciesRevision(layerId, spCode, pref, false);
        s.species.add(new SppRow(openingId, upper(standardsUnitId), code, spCode, layerId, ssuId, pref,
            sp.minHeight(), rev.orElse(1L)));
      }
      return true;
    } catch (RuntimeException ex) {
      if (!XmlStandardsMessages.handled(ex)) throw ex;
      w.add(XmlStandardsMessages.proLiteral("An " + XmlStandardsMessages.sqlErrm(ex)
          + " error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS_LAYER_SPP procedure"));
      return false;
    }
  }

  /**
   * {@code ACCUMULATE_MILESTONE} (PROD P:3152-3232) for each {@code MilestoneDeclaration}: label and type upper-cased,
   * comment raw, PROD's extent-feasible indicator as submitted. The SSU id is not kept (the live-SU lookup only fed
   * the revision count, which nothing reads; not ported).
   */
  boolean accumulateMilestones(XmlOpeningWork w, XmlStandardsState s) {
    if (w.openingId == null) return true;
    for (MilestoneXml m : XmlStandardsDom.milestones(w.opening())) {
      try {
        tooLarge(XmlStandardsMessages.tooLarge(MILESTONE_TEMP, "COMMENT_TEXT", m.comment(), 2000));
        tooLarge(XmlStandardsMessages.tooLarge(MILESTONE_TEMP, "SUBMITTED_BY", w.submission().submittedBy(), 30));
      } catch (RuntimeException ex) {
        w.add(XmlStandardsMessages.proLiteral("An " + XmlStandardsMessages.sqlCode(ex) + ","
            + XmlStandardsMessages.sqlErrm(ex) + " error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_MILESTONE"
            + " procedure"));
        return false;
      }
      s.milestones.add(new MilestoneRow(upper(m.standardsUnitId()), upper(m.milestoneType()), w.openingId,
          m.declarationDate(), m.comment(), m.extentFeasibleDeclaredInd(), w.submission().submissionId(),
          w.submission().submittedBy()));
    }
    return true;
  }

  /** A temp-column overflow raised ORA-12899 inside the procedure (an implicit validation, §6). */
  private static void tooLarge(String oraText) {
    if (oraText != null) throw new XmlStandardsColumnException(oraText);
  }

  private static String nul(String v) {
    return v == null || v.isEmpty() ? null : v;
  }

  /** ORA-12899 from a temp column. */
  static final class XmlStandardsColumnException extends org.springframework.dao.DataIntegrityViolationException {
    XmlStandardsColumnException(String oraText) {
      this(oraText, 12899);
    }

    XmlStandardsColumnException(String oraText, int oraNumber) {
      super(oraText, new java.sql.SQLException(oraText, "72000", oraNumber));
    }
  }
}
