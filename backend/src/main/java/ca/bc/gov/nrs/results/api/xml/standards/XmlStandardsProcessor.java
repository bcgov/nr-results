package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsMessages.pro;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311ArchiveDao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Dao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311LayerDao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.AmdSuValues;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSuRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.RegimeOffsets;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SppRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_PROCESS_XML.process_standards} (docs/legacy/esf-submissions.md §9 C.5; PROD PX 731-1615): the
 * submission classification and audit code, the deletion of SUs that were not resubmitted, then per SU (ordered by
 * label) either the live tables (SSU, milestones, regime-change audit, rationale comment, ecology, layers,
 * species, geometry) or, for a silviculture prescription amendment, the {@code _AMD} tables; finally the SU history
 * snapshot. The legacy cursor's per-row facts (new / existing, the stored regime and obligation) are read once,
 * when the loop starts, as Oracle's read consistency gave them to the cursor.
 *
 * <p>Errors end the procedure as its handlers did: rationale over 2000 characters is 303; any database error is
 * the literal "An SQLCODE, SQLERRM error has occurred in RESULTS_PROCESS_XML.PROCESS_STANDARDS package/procedure";
 * a keyed write that matched no row is "The record in table T has been previously modified by another user."
 * (register R7; legacy's row packages dropped it). {@code edit_ssid} is not re-run here: legacy wrote its errors to
 * RESULTS_VAL_XML_SUBS_TEMP, which nothing read after validation (they never surfaced), so it is not ported.
 */
@Component
public class XmlStandardsProcessor {

  private final XmlStandardsDao dao;
  private final XmlStandardsRules rules;
  private final Su311Dao su311;
  private final Su311LayerDao layers;
  private final Su311MilestoneDao milestones;
  private final Su311ArchiveDao archive;
  private final AuditService audit;

  public XmlStandardsProcessor(XmlStandardsDao dao, XmlStandardsRules rules, Su311Dao su311, Su311LayerDao layers,
      Su311MilestoneDao milestones, Su311ArchiveDao archive, AuditService audit) {
    this.dao = dao;
    this.rules = rules;
    this.su311 = su311;
    this.layers = layers;
    this.milestones = milestones;
    this.archive = archive;
    this.audit = audit;
  }

  /** The {@code cur_standards} columns read from the database when the loop opens. */
  record Facts(boolean newRec, boolean newAmdRec, Long oldRegime, String oldRegenObligation, BigDecimal oldMaxSoil,
      RegimeOffsets regime) {}

  void process(XmlOpeningWork w, XmlStandardsState s) {
    if (w.openingId == null) return;
    try {
      processStandards(w, s);
    } catch (Rationale303 ex) {
      w.add(pro(303, ""));
    } catch (RuntimeException ex) {
      if (!XmlStandardsMessages.handled(ex)) throw ex;
      if (XmlStandardsMessages.modified(ex)) {
        w.add(XmlStandardsMessages.proLiteral("The record in table "
            + XmlStandardsMessages.modifiedTable(ex, "STOCKING_STANDARD_UNIT")
            + " has been previously modified by another user."));
      } else {
        w.add(XmlStandardsMessages.proLiteral("An " + XmlStandardsMessages.sqlCode(ex) + ", "
            + XmlStandardsMessages.sqlErrm(ex) + " error has occurred in RESULTS_PROCESS_XML.PROCESS_STANDARDS"
            + " package/procedure"));
      }
    }
  }

  private void processStandards(XmlOpeningWork w, XmlStandardsState s) {
    long openingId = w.openingId;
    String action = w.actionCode;
    String user = w.submission().submittedBy();
    long submissionId = w.submission().submissionId();
    UserContext submitter = submitter(w);

    String trueAction = rules.trueActionCode(openingId, action, s);
    boolean spatialOnly = rules.standardSpatialOnly(openingId, s);

    // PX:892-948: the audit action code.
    String code = null;
    String auditStatus = null;
    Integer amendmentNumber = null;
    boolean silvPrescription = rules.isPrescriptionAmendment(openingId, trueAction);
    boolean sitePlanAmendment = rules.isSitePlanAmendment(openingId, action);
    if (rules.isPrescriptionAmendment(openingId, action)) {
      amendmentNumber = dao.amendmentNumber(openingId);
      code = "AMD";
      auditStatus = "AMD";
    } else if (sitePlanAmendment) {
      code = "SPA";
      amendmentNumber = archive.createAmendmentHistory(openingId, user);
    } else if (XmlStandardsRules.MINOR.equals(action)) {
      code = "MIN";
    } else if (XmlStandardsRules.VARIATION.equals(action)) {
      code = "VAR";
    } else if (XmlStandardsRules.UPDATE.equals(action)) {
      // CR 2016_12: a site plan 'U' is audited UPD (the true action stays V).
      code = rules.isSitePlan(openingId) ? "UPD" : rules.intentionIsUpdateOnly(openingId, s) ? "MIN" : "COR";
    }

    boolean replacingAll = false;
    if (!spatialOnly) {
      replacingAll = !rules.intentionIsUpdateOnly(openingId, s) && trueAction != null
          && !XmlStandardsRules.VARIATION.equals(trueAction) && !XmlStandardsRules.MINOR.equals(trueAction);
      if (silvPrescription) {
        deleteStandards(w, s, openingId, true);
      } else if (replacingAll) {
        deleteStandards(w, s, openingId, false);
      }
    }

    List<SuRow> rows = new ArrayList<>(s.sus);
    rows.sort(Comparator.comparing(SuRow::standardsUnitId, Comparator.nullsLast(Comparator.<String>naturalOrder())));
    List<Facts> facts = new ArrayList<>();
    for (SuRow su : rows) facts.add(facts(su));

    boolean any197 = false;
    for (int i = 0; i < rows.size(); i++) {
      SuRow su = rows.get(i);
      Facts f = facts.get(i);
      boolean election197 = e197(su.regimeId()) && !e197(f.oldRegime());
      if (code != null) {
        boolean frpa197 = election197 && ("MIN".equals(code)
            || "SPA".equals(code) && (f.oldRegime() == null || su311.fspIds(BigDecimal.valueOf(f.oldRegime())).isEmpty()));
        audit.startEvent(AuditEventRequest.forOpening(openingId, frpa197 ? "197" : code,
                "Stocking information modified.", user)
            .withOpeningStatus(auditStatus).withAmendmentNumber(amendmentNumber).withXmlSubmission(submissionId, "Y"));
        if (frpa197) any197 = true;
        if (XmlStandardsRules.adding(trueAction)) audit.stop();
      }
      if (!silvPrescription) {
        if (!spatialOnly) {
          processLive(w, s, su, f, trueAction, code, election197, replacingAll, submitter);
        }
        if (su.spatial()) dao.upsertGeometry(su, false, user);
      } else {
        processAmendment(s, su, f, user);
      }
    }

    // PX:1572-1595.
    audit.stop();
    if (!"AMD".equals(code)) {
      archive.archive(openingId, any197 ? "197" : code == null ? "ES" : code, amendmentNumber, submissionId, user);
    }
  }

  /** {@code delete_standards} / {@code delete_standards_amd}: omitted labels, unless any FG is declared (319). */
  private void deleteStandards(XmlOpeningWork w, XmlStandardsState s, long openingId, boolean amendment) {
    List<String> submitted = s.sus.stream().map(SuRow::standardsUnitId).toList();
    List<ExistingSuRow> existing = amendment ? dao.existingAmdSus(openingId) : dao.existingSus(openingId);
    for (ExistingSuRow e : existing) {
      if (submitted.contains(e.standardsUnitId())) continue;
      if (dao.anyFgDeclared(e.ssuId(), amendment)) {
        w.add(pro(319, "Cannot delete SUs that have FG declared."));
        continue;
      }
      if (amendment) {
        dao.deleteAmdSu(e.ssuId(), e.revisionCount());
      } else {
        dao.unlinkForestCover(e.ssuId(), openingId);
        dao.removeAllLayers(e.ssuId(), false);
        milestones.removeSu(e.ssuId());
        su311.removeSu(e.ssuId(), e.revisionCount(), dao.ecologyRevision(e.ssuId()));
      }
    }
  }

  Facts facts(SuRow su) {
    boolean live = dao.liveSuExists(su.ssuId());
    boolean amd = dao.amdSuExists(su.ssuId());
    Long oldRegime = live ? dao.suRegime(su.ssuId(), false).flatMap(r -> r).orElse(null) : null;
    String oldObligation = dao.hasMilestone(su.ssuId(), "RG") ? "Y" : live || amd ? "N" : null;
    return new Facts(!live, !amd, oldRegime, oldObligation, live ? dao.liveMaxSoil(su.ssuId()) : null,
        dao.regimeOffsets(su.regimeId()));
  }

  /** The non-amendment branch (PX:1037-1336) when not spatial-only. */
  private void processLive(XmlOpeningWork w, XmlStandardsState s, SuRow su, Facts f, String trueAction, String code,
      boolean election197, boolean replacingAll, UserContext submitter) {
    long openingId = w.openingId;
    String user = submitter.userId();
    boolean minor = XmlStandardsRules.MINOR.equals(trueAction);

    // STOCKING_STANDARD_UNIT setters.
    boolean setRegime;
    boolean setNet;
    BigDecimal soil;
    if (rules.intentionIsUpdateOnly(openingId, s) || minor) {
      setNet = su.netArea() != null;
      setRegime = election197;
      soil = election197 ? su.maxSoil() : null;
    } else {
      setNet = true;
      setRegime = true;
      soil = su.maxSoil();
    }
    // Alert 115705: a Minor Amendment keeps the stored max soil disturbance.
    if (!f.newRec() && minor) soil = f.oldMaxSoil();

    if (f.newRec()) {
      dao.insertSsu(new SuRow(su.ssuId(), setRegime ? su.regimeId() : null, su.openingId(), su.ecologyId(),
          setNet ? su.netArea() : null, su.bgcZone(), su.bgcSubzone(), su.bgcVariant(), su.bgcPhase(),
          su.becSiteSeries(), su.becSiteType(), su.becSeral(), soil, su.standardsUnitId(), su.regenDelay(),
          su.regenObligationInd(), su.earlyOffset(), su.lateOffset(), su.rationale(), su.revisionCount(),
          su.ecoRevisionCount(), su.spatialPresentInd(), su.captureMethodCode(), su.dataSourceCode(),
          su.observationDate(), su.dataQualityComment(), su.geometry()), user);
      createMilestones(openingId, su, submitter);
    } else {
      // Only a correction is not a variance: NULL != 'COR' is unknown, so no code leaves it unset.
      String variance = code != null && !"COR".equals(code) ? "Y" : null;
      dao.updateSsu(su.ssuId(), su.revisionCount(), su.standardsUnitId(), setRegime, su.regimeId(), setNet,
          su.netArea(), soil, variance, user);
      if (!rules.intentionIsUpdateOnly(openingId, s)
          && (XmlStandardsRules.ne(trueAction, XmlStandardsRules.MINOR) || "MIN".equals(code) && election197)) {
        updateMilestones(openingId, su, f, submitter);
      }
    }
    if (!rules.intentionIsUpdateOnly(openingId, s) && XmlStandardsRules.ne(trueAction, XmlStandardsRules.MINOR)) {
      audit.auditRegimeChange(openingId, su.regimeId(), f.oldRegime(), "ES", w.submission().submissionId(), "Y", user,
          false);
    }
    if (su.rationale() != null) {
      if (su.rationale().length() > 2000) throw new Rationale303();
      // Always a new comment (the id of an existing one cannot be anticipated).
      su311.upsertRationale(su.ssuId(), su.rationale(), null, submitter);
    }
    if (XmlStandardsRules.adding(trueAction)) audit.stop();

    // STOCKING_ECOLOGY: update-only touches it only when a zone was submitted.
    if (!rules.intentionIsUpdateOnly(openingId, s) || su.bgcZone() != null) {
      if (f.newRec()) {
        dao.insertEcology(su, false, user);
      } else {
        dao.updateEcology(su, false, user);
      }
    }

    // STOCKING_LAYER / STOCKING_LAYER_SPECIES.
    if (replacingAll || XmlStandardsRules.VARIATION.equals(trueAction) || "MIN".equals(code) && e197(su.regimeId())) {
      boolean submitted = writeLayers(s, su, false, user);
      if (!submitted && (f.newRec() || su.regimeId() != null)) {
        dao.removeAllLayers(su.ssuId(), false);
        if (su.regimeId() != null) {
          layers.createForRegime(su.openingId(), su.ssuId(), su.regimeId(), submitter);
        } else {
          layers.createNoRegime(su.openingId(), su.ssuId(), submitter);
        }
      }
    }
  }

  /**
   * {@code RESULTS_MILESTONES.create_milestones(opening, ssu, regime, obligation, delay, early, late, user, NULL)}:
   * a submitted obligation gives PH plus RG + FG ('Y') or NR ('N') from the submitted offsets
   * ({@code create_milestones_no_regime}); otherwise the shared 311 port (no regime: PH, RG, FG empty; a regime: its
   * offsets).
   */
  private void createMilestones(long openingId, SuRow su, UserContext submitter) {
    String obl = su.regenObligationInd();
    if (obl == null) {
      milestones.createMilestones(openingId, su.ssuId(), su.regimeId(), submitter);
      return;
    }
    String user = submitter.userId();
    dao.insertMilestone(openingId, su.ssuId(), "PH", null, null, user);
    if ("Y".equals(obl)) {
      dao.insertMilestone(openingId, su.ssuId(), "RG", null, su.regenDelay(), user);
      dao.insertMilestone(openingId, su.ssuId(), "FG", su.earlyOffset(), su.lateOffset(), user);
    } else if ("N".equals(obl)) {
      dao.insertMilestone(openingId, su.ssuId(), "NR", su.earlyOffset(), su.lateOffset(), user);
    }
  }

  /**
   * {@code update_su_milestones} with the submitted values before the regime's; a declared RG keeps its stored
   * late offset ({@code RESULTS_GET_LATEREGEN_OFFSET}).
   */
  private void updateMilestones(long openingId, SuRow su, Facts f, UserContext submitter) {
    RegimeOffsets r = f.regime();
    boolean y = "Y".equals(su.regenObligationInd());
    boolean n = "N".equals(su.regenObligationInd());
    Integer delay = dao.regenerationDeclared(su.ssuId())
        ? nvl(dao.lateRegenOffset(su.ssuId()), r.regenDelay()) : nvl(su.regenDelay(), r.regenDelay());
    milestones.updateSuMilestones(openingId, su.ssuId(),
        su.regenObligationInd() != null ? su.regenObligationInd() : r.regenObligationInd(), f.oldRegenObligation(),
        delay, nvl(y ? su.earlyOffset() : null, r.fgEarly()), nvl(y ? su.lateOffset() : null, r.fgLate()),
        nvl(n ? su.earlyOffset() : null, r.nrEarly()), nvl(n ? su.lateOffset() : null, r.nrLate()), submitter);
  }

  /** The amendment branch (PX:1371-1567): the {@code _AMD} tables only; runs even when spatial-only. */
  private void processAmendment(XmlStandardsState s, SuRow su, Facts f, String user) {
    RegimeOffsets r = f.regime();
    boolean y = "Y".equals(su.regenObligationInd());
    boolean n = "N".equals(su.regenObligationInd());
    String rationale = su.rationale() == null ? null : su.rationale().strip();
    if (rationale != null && rationale.isEmpty()) rationale = null;
    if (rationale != null && rationale.length() > 2000) rationale = rationale.substring(0, 2000);
    AmdSuValues v = new AmdSuValues(su.regimeId(), su.maxSoil(), su.netArea(),
        nvl(y ? su.earlyOffset() : null, r.fgEarly()), nvl(y ? su.lateOffset() : null, r.fgLate()),
        nvl(n ? su.earlyOffset() : null, r.nrEarly()), nvl(n ? su.lateOffset() : null, r.nrLate()),
        nvl(su.regenDelay(), r.regenDelay()),
        su.regenObligationInd() != null ? su.regenObligationInd()
            : r.regenObligationInd() != null ? r.regenObligationInd() : "N",
        rationale);
    if (f.newAmdRec()) {
      dao.insertSsuAmd(su, v, user);
      dao.insertEcology(su, true, user);
    } else {
      dao.updateSsuAmd(su, v, user);
      dao.updateEcology(su, true, user);
    }
    if (su.spatial()) dao.upsertGeometry(su, true, user);
    boolean submitted = writeLayers(s, su, true, user);
    if (!submitted && (f.newAmdRec() || su.regimeId() != null)) {
      dao.removeAllLayers(su.ssuId(), true);
      if (su.regimeId() != null) {
        dao.createAmdLayersForRegime(su.openingId(), su.ssuId(), su.regimeId(), user);
      } else {
        dao.createAmdLayerNoRegime(su.openingId(), su.ssuId(), user);
      }
    }
  }

  /**
   * {@code delete_layers(_amd)}, then each temp layer of the SU {@code ORDER BY stocking_layer_code}: add or
   * change, {@code delete_species(_amd)} for both lists, then the preferred and the acceptable species in cursor
   * order (live: {@code species_order} 1..n per list).
   *
   * @return whether any layer was submitted for the SU
   */
  private boolean writeLayers(XmlStandardsState s, SuRow su, boolean amendment, String user) {
    List<LayerRow> submitted = new ArrayList<>(s.layersOfSu(su.ssuId()));
    dao.deleteLayersNotSubmitted(su.ssuId(), submitted.stream().map(LayerRow::stockingLayerCode).toList(), amendment);
    submitted.sort(Comparator.comparing(LayerRow::stockingLayerCode,
        Comparator.nullsLast(Comparator.<String>naturalOrder())));
    List<Boolean> exists = new ArrayList<>();
    for (LayerRow l : submitted) exists.add(dao.layerExists(l.stockingLayerId(), amendment));
    for (int i = 0; i < submitted.size(); i++) {
      LayerRow l = submitted.get(i);
      if (exists.get(i)) {
        dao.updateLayer(l, amendment, user);
      } else {
        dao.insertLayer(l, amendment, user);
      }
      long layerId = l.stockingLayerId();
      dao.deleteSpeciesNotSubmitted(layerId, "Y", codes(s.species(layerId, "Y")), amendment);
      dao.deleteSpeciesNotSubmitted(layerId, "N", codes(s.species(layerId, "N")), amendment);
      for (String pref : List.of("Y", "N")) {
        List<SppRow> spp = s.species(layerId, pref);
        List<Boolean> sppExists = new ArrayList<>();
        for (SppRow sp : spp) sppExists.add(dao.speciesExists(layerId, sp.speciesCode(), amendment));
        int index = 1;
        for (int j = 0; j < spp.size(); j++) {
          if (sppExists.get(j)) {
            dao.updateSpecies(spp.get(j), layerId, index, amendment, user);
          } else {
            dao.insertSpecies(spp.get(j), layerId, index, amendment, user);
          }
          index++;
        }
      }
    }
    return !submitted.isEmpty();
  }

  private static List<String> codes(List<SppRow> spp) {
    return spp.stream().map(SppRow::speciesCode).toList();
  }

  private boolean e197(Long regime) {
    return regime != null && su311.isElection197(BigDecimal.valueOf(regime));
  }

  private static Integer nvl(Integer a, Integer b) {
    return a != null ? a : b;
  }

  /** The submitter as the row user ({@code submitted_by}, {@code DIRECTORY\ACCOUNT}). */
  static UserContext submitter(XmlOpeningWork w) {
    UserContext u = w.submission().user();
    String id = w.submission().submittedBy();
    if (u == null) return new UserContext(id, null, false, null, "", "", "");
    return new UserContext(id, u.effectiveRole(), u.ministry(), u.orgUnitNo(), u.orgLevel(), u.clientNumber(),
        u.clientLocnCode());
  }

  /** {@code e_rational_comments_overlimit}. */
  static final class Rationale303 extends RuntimeException {
    Rationale303() {
      super("rationale comment over 2000 characters", null, false, false);
    }
  }
}
