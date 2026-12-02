package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.OpeningRow;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.Regime;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.SuValues;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.CopyLayersRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Declared;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.DiscardRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Layer;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.RationaleSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.RegimeDefaults;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Screen;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Species;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SpeciesDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SpeciesSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Su;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.WriteResult;
import ca.bc.gov.nrs.results.api.opening.stocking.view.ApprovedSu;
import ca.bc.gov.nrs.results.api.opening.stocking.view.ApprovedSuReader;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Approved;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.ApprovedLayer;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.ApprovedSpecies;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import java.util.Optional;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS312 Stocking Standard Amendment Request (major amendment): edits the
 * opening's {@code *_AMD} copy while the opening is AMD (docs/legacy/screens.md
 * "S312"; docs/legacy/plsql-catalog.md RESULTS_312_*). One method per legacy
 * package action, in the legacy order of steps, on the write template
 * (docs/opening-writes.md).
 *
 * <p>The amendment itself is created elsewhere: RESULTS310 "Amendment"
 * ({@code RESULTS_310_STOCKING_STDS.MAINLINE('AMENDMENT')} ->
 * {@code RESULTS_OPENING.CREATE_AMENDMENT}). This screen only edits and
 * discards it.
 *
 * <p>Every write first applies the MAINLINE gate (RESULTS_GET_AMENDMENT_NUMBER
 * NULL: "The opening status has been modified by another user."). Legacy's
 * layer/species/copy packages had no gate and relied on the opening touch
 * ({@code UPDATE_AUDIT_INFO(...,'AMD')}); the outcome for a non-AMD opening is
 * the same message.
 */
@Service
public class Amd312Service {

  static final String ACTION = "AMD";
  static final String LAYER_CODES = "I1234";

  private final Amd312Dao dao;
  private final ApprovedSuReader approvedReader;
  private final Amd312StandardEdits edits;
  private final OpeningWriteSupport writes;
  private final AuditService audit;
  private final TombstoneService tombstones;
  private final ExhibitASpatial exhibitA;

  public Amd312Service(Amd312Dao dao, ApprovedSuReader approvedReader, Amd312StandardEdits edits,
      OpeningWriteSupport writes, AuditService audit, TombstoneService tombstones, ExhibitASpatial exhibitA) {
    this.dao = dao;
    this.approvedReader = approvedReader;
    this.edits = edits;
    this.writes = writes;
    this.audit = audit;
    this.tombstones = tombstones;
    this.exhibitA = exhibitA;
  }

  // ── GET ──────────────────────────────────────────────────────────────

  /**
   * MAINLINE('GET') plus the layer and species GETs and the compare beans
   * (legacy handleGet / initCompareBeans).
   *
   * @param suId      the SU to show (legacy bucket SU / pager); the first when absent or unknown
   * @param layerCode the layer tab (I, 1..4); the legacy default when absent
   */
  @Transactional(readOnly = true)
  public Screen get(long openingId, Long suId, String layerCode, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Integer amendment = dao.amendmentNumber(openingId);
    if (amendment == null) throw statusChanged();
    OpeningRow o = dao.opening(openingId);
    if (o == null) throw statusChanged();
    List<Su> sus = dao.sus(openingId);
    int index = sus.isEmpty() ? -1 : 0;
    for (int i = 0; suId != null && i < sus.size(); i++) {
      if (sus.get(i).stockingStandardUnitId() == suId) index = i;
    }
    Su su = index < 0 ? null : sus.get(index);
    String[] submitted = dao.submitted(openingId);
    String spatial = Amd312StandardEdits.spatialRequired(dao.spatialDates(openingId, o.openCategoryCode()),
        o.approveDate()) ? "Y" : "N";
    if (su == null) {
      return new Screen(openingId, o.statusCode(), o.revisionCount(), amendment, text(o.approveDate()),
          o.openCategoryCode(), spatial, submitted[0], submitted[1], sus, -1, Declared.NONE,
          defaultLayer(Map.of()), null, List.of(), List.of(), null, List.of());
    }
    Amd312Milestones.Derived d = Amd312Milestones.derive(dao.milestones(su.stockingStandardUnitId()));
    Declared declared = new Declared(text(d.regenDeclared()), text(d.fgDeclared()), text(d.nrDeclared()));
    String code = layerCode != null && layerCode.length() == 1 && LAYER_CODES.contains(layerCode) ? layerCode
        : defaultLayer(su.layerIds());
    Layer layer = su.revisionCountSsua() == null ? null : dao.layer(su.stockingStandardUnitId(), code);
    List<Species> preferred = layer == null ? List.of() : dao.species(layer.stockingLayerId(), "Y");
    List<Species> acceptable = layer == null ? List.of() : dao.species(layer.stockingLayerId(), "N");
    return new Screen(openingId, o.statusCode(), o.revisionCount(), amendment, text(o.approveDate()),
        o.openCategoryCode(), spatial, submitted[0], submitted[1], sus, index, declared, code, layer, preferred,
        acceptable, approved(approvedReader.read(openingId, su.stockingStandardUnitId()), code),
        dao.fspLinks(su.standardsRegimeId().isEmpty() ? null : Long.valueOf(su.standardsRegimeId())));
  }

  /**
   * Legacy initCompareBeans (RESULTS_311_APP_VAR GET_COMPARE + 311 layer / species
   * GETs) from {@link ApprovedSuReader}: the live SU with the same id, its layer
   * with the shown layer <i>code</i> (legacy read the compare layer by SU and
   * code), and that layer's species. An SU only in the amendment compares with
   * blanks (legacy NO_DATA_FOUND left the compare bean empty).
   */
  static Approved approved(Optional<ApprovedSu> live, String layerCode) {
    if (live.isEmpty()) {
      return new Approved(false, "", "", "", "", "", "", "", "", "",
          new BecFields(null, null, null, null, null, null, null), ApprovedLayer.EMPTY, List.of(), List.of());
    }
    ApprovedSu s = live.get();
    ApprovedSu.Ecology e = s.ecology();
    ApprovedSu.Obligations o = s.obligations();
    BecFields bec = e == null ? new BecFields(null, null, null, null, null, null, null)
        : new BecFields(e.bgcZoneCode(), e.bgcSubzoneCode(), e.bgcVariant(), e.bgcPhase(), e.becSiteSeries(),
            e.becSiteType(), e.becSeral());
    ApprovedSu.Layer l = s.layers().stream().filter(x -> layerCode.equals(x.stockingLayerCode())).findFirst()
        .orElse(null);
    ApprovedLayer layer = l == null ? ApprovedLayer.EMPTY : new ApprovedLayer(Amd312Dao.num(l.targetStocking()),
        Amd312Dao.num(l.minHorizontalDistance()), Amd312Dao.num(l.minPrefStockingStandard()),
        Amd312Dao.num(l.minStockingStandard()), Amd312Dao.num(l.residualBasalArea()),
        Amd312Dao.num(l.minPostSpacing()), Amd312Dao.num(l.maxPostSpacing()), Amd312Dao.num(l.maxConifer()),
        Amd312Dao.num(l.hghtRelativeToComp()), Amd312Dao.nz(l.treeSizeUnitCode()));
    List<ApprovedSpecies> pref = l == null ? List.of() : l.species().stream()
        .filter(x -> "Y".equals(x.preferredInd()))
        .map(x -> new ApprovedSpecies(x.silvTreeSpeciesCode(), Amd312Dao.num(x.minHeight()))).toList();
    List<ApprovedSpecies> acc = l == null ? List.of() : l.species().stream()
        .filter(x -> "N".equals(x.preferredInd()))
        .map(x -> new ApprovedSpecies(x.silvTreeSpeciesCode(), Amd312Dao.num(x.minHeight()))).toList();
    return new Approved(true, Amd312Dao.nz(s.standardsUnitId()), Amd312Dao.num(s.netArea()),
        Amd312Dao.num(s.maxAllowSoilDisturbancePct()),
        s.standardsRegimeId() == null ? "" : s.standardsRegimeId().toString(),
        o == null ? "" : Amd312Dao.num(o.regenDelayOffsetYrs()), o == null ? "" : Amd312Dao.num(o.fgEarlyOffsetYrs()),
        o == null ? "" : Amd312Dao.num(o.fgLateOffsetYrs()), o == null ? "" : Amd312Dao.num(o.noRegenEarlyOffsetYrs()),
        o == null ? "" : Amd312Dao.num(o.noRegenLateOffsetYrs()), bec, layer, pref, acc);
  }

  /**
   * setDefaultLayerId: the single layer, else 4, 3, 2, 1; with no layer at
   * all getLayerSelectedId fell back to "I".
   */
  static String defaultLayer(Map<String, Long> layerIds) {
    for (String c : List.of("I", "4", "3", "2", "1")) {
      if (layerIds.containsKey(c)) return c;
    }
    return "I";
  }

  /** processStandardResults: the regime's obligation, offsets and additional standards (RESULTS_505 GET). */
  @Transactional(readOnly = true)
  public RegimeDefaults regimeDefaults(long openingId, long regimeId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Regime r = dao.regime(regimeId);
    if (r == null) return new RegimeDefaults(Long.toString(regimeId), "", "", "", "", "", "", "", "");
    return new RegimeDefaults(Long.toString(r.id()), r.name(), Amd312Dao.nz(r.regenObligationInd()),
        Amd312Dao.num(r.regenDelayOffsetYrs()), Amd312Dao.num(r.freeGrowEarlyOffsetYrs()),
        Amd312Dao.num(r.freeGrowLateOffsetYrs()), Amd312Dao.num(r.noRegenEarlyOffsetYrs()),
        Amd312Dao.num(r.noRegenLateOffsetYrs()), r.additionalStandards());
  }

  // ── SU header ───────────────────────────────────────────────────────

  /**
   * Save ({@code Save_Su}) = MAINLINE('SAVE_SU'): Java form validators, then
   * the AMD audit event, edit_standard_amd, the SSU_AMD add/change, the regime
   * change audit, STOCKING_ECOLOGY_AMD, the layers on add or regime change,
   * and SAVE's obligation edit and opening touch. "Include Exhibit A Spatial"
   * (woodlot categories only, as {@code displayExhibitASpatial} showed it)
   * copies the Exhibit A polygon into STOCKING_STANDARD_AMD_GEOMETRY right after
   * the SSU_AMD add/change ({@code CREATE_SSU_AMEND_GEOMETRY}; no audit trigger).
   */
  @Transactional
  public WriteResult saveSu(long openingId, SuSaveRequest request, UserContext user) {
    Gate g = begin(openingId, request.keyCheck(), user);
    SuSaveRequest r = forceFormats(request);
    Long ssuId = r.stockingStandardUnitId();
    boolean adding = ssuId == null;
    Map<String, Object> loaded = adding ? null : dao.readSu(ssuId);
    if (!adding && loaded == null) throw new BusinessRuleException(RevisionCheck.modified2());
    String loadedRegime = adding ? "" : Amd312Dao.num((BigDecimal) loaded.get("STANDARDS_REGIME_ID"));
    String rationale = adding ? null : (String) loaded.get("AMENDMENT_RATIONALE_COMMENT");
    List<Amd312Milestones.Row> milestones = adding ? List.of() : dao.milestones(ssuId);
    String displayOnly = adding ? "" : milestones.stream().anyMatch(m -> m.declaredDate() != null) ? "Y" : "N";
    Amd312FormRules.saveSu(r, loadedRegime, displayOnly, rationale, b -> dao.validateBgc(b) != null).throwIfAny();

    audit.startEvent(event(openingId, g, adding ? "Stocking information added." : "Stocking information modified."));
    Long regimeId = regimeId(r.standardsRegimeId());
    BigDecimal netArea = bd(r.netArea(), "Net Area To be Reforested");
    BigDecimal maxSoil = bd(r.maxAllowSoilDistPct(), "Max Soil Disturbance");
    Amd312StandardEdits.Result checked = edits.edit(openingId, ssuId, r.standardsUnitId(), maxSoil, r.bec(), regimeId,
        netArea, tombstones.get(openingId, user).keys().clientNumber());
    if (!checked.errors().isEmpty()) throw new BusinessRuleException(checked.errors());
    BecFields bec = checked.bec();

    Amd312Milestones.Derived derived = Amd312Milestones.derive(milestones);
    Long prevRegime = adding ? null : regimeOf(loaded);
    boolean regimeChanged = regimeId != null && !regimeId.equals(prevRegime == null ? -999999L : prevRegime);
    BigDecimal delay = bd(r.regenDelayOffsetYrs(), "Regen");
    BigDecimal fgEarly = bd(r.freeGrowEarlyOffsetYrs(), "Early (Freegrow)");
    BigDecimal fgLate = bd(r.freeGrowLateOffsetYrs(), "Late (Freegrow)");
    BigDecimal nrEarly = bd(r.noRegenEarlyOffsetYrs(), "Early (Freegrow)");
    BigDecimal nrLate = bd(r.noRegenLateOffsetYrs(), "Late (Freegrow)");
    String ind = nullIfEmpty(r.regenObligationInd());
    if (regimeChanged) {
      Regime regime = dao.regime(regimeId);
      fgEarly = regime == null ? null : regime.freeGrowEarlyOffsetYrs();
      fgLate = regime == null ? null : regime.freeGrowLateOffsetYrs();
      nrEarly = regime == null ? null : regime.noRegenEarlyOffsetYrs();
      nrLate = regime == null ? null : regime.noRegenLateOffsetYrs();
      ind = regime == null ? null : regime.regenObligationInd();
      // alert 115715: keep the live regen delay once regeneration is declared.
      delay = Amd312Milestones.regenerationDeclared(milestones) ? derived.regenDelay()
          : regime == null ? null : regime.regenDelayOffsetYrs();
    }
    boolean includeExhibitA = "Y".equals(request.includeExhibitAInd()) && woodlot(openingId, user);
    if (adding) {
      ssuId = dao.insertSu(new SuValues(openingId, r.standardsUnitId(), regimeId, netArea, maxSoil, "N", delay,
          ind == null ? "Y" : ind, nrEarly, nrLate, fgEarly, fgLate, null), user);
      if (includeExhibitA) exhibitA.createSsuAmendGeometry(openingId, ssuId, user.userId());
      dao.insertEcology(null, openingId, ssuId, bec, user);
    } else {
      dao.updateSu(ssuId, require(r.revisionCountSsua()), new SuValues(openingId, r.standardsUnitId(), regimeId,
          netArea, maxSoil, "Y", delay, ind, nrEarly, nrLate, fgEarly, fgLate, rationale), user);
      if (includeExhibitA) exhibitA.createSsuAmendGeometry(openingId, ssuId, user.userId());
      if (regimeChanged) {
        audit.auditRegimeChange(openingId, regimeId, prevRegime, ACTION, null, "N", user.userId(), false);
      }
      dao.updateEcology(ssuId, r.revisionCountSe(), bec, user);
    }
    if (adding || regimeChanged) {
      if (regimeId != null) {
        dao.deleteLayersOfSu(ssuId);
        createLayersFromRegime(openingId, ssuId, regimeId, user);
      } else {
        dao.insertLayer(null, openingId, ssuId, "I", blankLayer(), user);
      }
    }
    // SAVE(...) with the original SSU_AMD revision: its CHANGE never matched (already bumped, or NULL on
    // add), so only its obligation edit and the opening touch had an effect.
    obligationEditAndTouch(openingId, ssuId, r.regenObligationInd(), r.openingRevisionCount(), user);
    return new WriteResult(ssuId, !loadedRegime.equals(Amd312FormRules.nz(r.standardsRegimeId())),
        includeExhibitA);
  }

  /** {@code displayExhibitASpatial}: the box is shown (and so posted) for a category ending in 'WL'. */
  private boolean woodlot(long openingId, UserContext user) {
    String category = tombstones.get(openingId, user).openCategoryCode();
    return category != null && category.endsWith("WL");
  }

  /**
   * Rationale Save = MAINLINE('SAVE'): the rationale, with the SU's other
   * values as loaded (forceFormats blanked the inactive obligation group).
   * Legacy registered no Java validator for it (the 2000 limit is on Save_Su).
   */
  @Transactional
  public WriteResult saveRationale(long openingId, RationaleSaveRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    audit.startEvent(event(openingId, g, "Stocking information modified."));
    long ssuId = require(r.stockingStandardUnitId());
    Map<String, Object> loaded = dao.readSu(ssuId);
    if (loaded == null) throw new BusinessRuleException(RevisionCheck.modified2());
    String ind = (String) loaded.get("REGEN_OBLIGATION_IND");
    boolean regen = "Y".equals(ind);
    RuleViolation edit = Amd312Milestones.regenNoRegenEdit(dao.milestones(ssuId),
        Amd312Milestones.obligationInd(dao.milestones(ssuId)), ind);
    if (edit != null) throw new BusinessRuleException(edit);
    dao.updateSuObligation(ssuId, require(r.revisionCountSsua()), new SuValues(openingId,
        (String) loaded.get("STANDARDS_UNIT_ID"), null, null, null, "Y",
        regen ? (BigDecimal) loaded.get("REGEN_DELAY_OFFSET_YRS") : null, ind,
        regen ? null : (BigDecimal) loaded.get("NO_REGEN_EARLY_OFFSET_YRS"),
        regen ? null : (BigDecimal) loaded.get("NO_REGEN_LATE_OFFSET_YRS"),
        regen ? (BigDecimal) loaded.get("FREE_GROWING_EARLY_OFFSET_YRS") : null,
        regen ? (BigDecimal) loaded.get("FREE_GROWING_LATE_OFFSET_YRS") : null,
        nullIfEmpty(r.amendmentRationaleComment())), user);
    touch(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssuId, false);
  }

  /**
   * Delete ({@code Delete_Su}) = MAINLINE('REMOVE_SU'): FG declared is
   * appended, then REMOVE_EDITS still runs (status APP/AMD, then live forest
   * cover only when nothing failed yet); with no error, the audit event and
   * REMOVE_AMENDED_SU.
   */
  @Transactional
  public WriteResult deleteSu(long openingId, SuDeleteRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    long ssuId = require(r.stockingStandardUnitId());
    List<RuleViolation> errors = new ArrayList<>();
    if (Amd312Milestones.freeGrowingDeclared(dao.milestones(ssuId))) {
      errors.add(RuleViolation.error("results.web.usr.database.record.cannot.deleteSU.milestone.FG"));
    }
    if (!List.of("APP", "AMD").contains(g.op().openingStatusCode())) {
      errors.add(RuleViolation.error("results.web.usr.database.record.deleteSUStatus"));
    }
    if (errors.isEmpty() && dao.forestCoverCount(ssuId) > 0) {
      errors.add(RuleViolation.error("results.web.usr.database.record.deleteSUChildFC"));
    }
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
    audit.startEvent(event(openingId, g, "Stocking information deleted."));
    dao.deleteLayersOfSu(ssuId);
    dao.deleteSu(ssuId, r.revisionCountSe(), require(r.revisionCountSsua()));
    touch(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssuId, false);
  }

  // ── layers ──────────────────────────────────────────────────────────

  /** Save Layer = RESULTS_312_SUB_LAYERS_AMD SAVE (add when no revision). */
  @Transactional
  public WriteResult saveLayer(long openingId, LayerSaveRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    Amd312FormRules.saveLayer(r).throwIfAny();
    audit.startEvent(event(openingId, g, "Stocking layer information modified."));
    long ssuId = require(r.stockingStandardUnitId());
    List<Object> values = Arrays.asList(bd(r.targetStocking(), "Well Spaced Trees (Target)"),
        bd(r.minHorizontalDistance(), "Well Spaced Trees (Min Horiz)"),
        bd(r.minPrefStockingStandard(), "Well Spaced Trees (Min Pref)"),
        bd(r.minStockingStandard(), "Well Spaced Trees (Min)"), bd(r.residualBasalArea(), "Residual Basal Area"),
        bd(r.minPostSpacing(), "Post Spacing Density (Min)"), bd(r.maxPostSpacing(), "Post Spacing Density (Max)"),
        bd(r.maxConifer(), "Max Coniferous"), bd(r.hghtRelativeToComp(), "Height Relative to Comp"),
        nullIfEmpty(r.treeSizeUnitCode()));
    if (r.revisionCount() == null) {
      dao.insertLayer(r.stockingLayerId(), openingId, ssuId, r.stockingLayerCode(), values, user);
    } else {
      dao.updateLayer(require(r.stockingLayerId()), r.revisionCount(), values, user);
    }
    dao.flagSuAmended(ssuId, true);
    touch(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssuId, false);
  }

  /**
   * Delete Layer = RESULTS_312_SUB_LAYERS_AMD REMOVE: refused while species
   * exist (Java and VALIDATE_REMOVE, same keys), otherwise every value is
   * blanked; the row stays.
   */
  @Transactional
  public WriteResult deleteLayer(long openingId, LayerRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    long layerId = require(r.stockingLayerId());
    long[] counts = dao.speciesCounts(layerId);
    Violations v = new Violations();
    if (counts[0] > 0) v.add(RuleViolation.error("results.web.error.usr.no.pref.species.allowed.for.delete"));
    if (counts[1] > 0) v.add(RuleViolation.error("results.web.error.usr.no.acc.species.allowed.for.delete"));
    v.throwIfAny();
    audit.startEvent(event(openingId, g, "Stocking layer information deleted."));
    dao.updateLayer(layerId, require(r.revisionCount()), blankLayer(), user);
    Long ssu = dao.layerSu(layerId);
    if (ssu == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.flagSuAmended(ssu, true);
    touch(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssu, false);
  }

  /**
   * Convert To Multi / Single Layer = RESULTS_STOCKING_LAYER_AMD.CONVERT_LAYERS
   * (the label is not passed; the SU's layers decide). The audit event has no
   * description (legacy never assigned it). The opening touch has no status
   * check, so the button's "status AMD" rule is enforced here (register S9).
   */
  @Transactional
  public WriteResult convertLayers(long openingId, LayerRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    requireAmd(g);
    long ssuId = require(r.stockingStandardUnitId());
    audit.startEvent(event(openingId, g, null));
    List<Map<String, Object>> layers = dao.layersOfSu(ssuId);
    List<Map<String, Object>> even = layers.stream().filter(l -> "I".equals(l.get("STOCKING_LAYER_CODE"))).toList();
    List<Map<String, Object>> uneven = layers.stream()
        .filter(l -> List.of("1", "2", "3", "4").contains(l.get("STOCKING_LAYER_CODE"))).toList();
    if (!even.isEmpty() && uneven.isEmpty()) {
      for (Map<String, Object> l : even) dao.recodeLayer(id(l), "4", user);
      for (String c : List.of("1", "2", "3")) dao.insertLayer(null, openingId, ssuId, c, blankLayer(), user);
    } else if (!uneven.isEmpty() && even.isEmpty()) {
      List<Map<String, Object>> desc = new ArrayList<>(uneven);
      desc.sort((a, b) -> ((String) b.get("STOCKING_LAYER_CODE")).compareTo((String) a.get("STOCKING_LAYER_CODE")));
      dao.recodeLayer(id(desc.get(0)), "I", user);
      for (Map<String, Object> l : desc.subList(1, desc.size())) dao.deleteLayer(id(l));
    } else if (even.isEmpty()) {
      dao.insertLayer(null, openingId, ssuId, "I", blankLayer(), user);
    } else {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.indeterminateLayer"));
    }
    if (r.openingRevisionCount() == null) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING"));
    }
    writes.touchOpening(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssuId, false);
  }

  /**
   * Copy Layers = RESULTS_COPY_STND_LAYER 'RESULTS312' (copy_layers_312): per
   * checked code, insert a copy when the layer is missing, refill it when it
   * exists and is empty, else stop with layerRecordExists (all rolled back).
   * No variance flag and no opening touch, as legacy. The button's "status
   * AMD" rule is enforced here (register S9).
   */
  @Transactional
  public WriteResult copyLayers(long openingId, CopyLayersRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    requireAmd(g);
    OpeningRow o = dao.opening(openingId);
    List<String> targets = r.copyToLayers() == null ? List.of() : r.copyToLayers();
    List<String> heights = r.stockingLayerId() == null ? List.of() : dao.speciesMinHeights(r.stockingLayerId());
    Amd312FormRules.copyLayers(targets, heights, o == null ? null : o.approveDate()).throwIfAny();
    audit.startEvent(event(openingId, g, "Stocking species information modified."));
    long ssuId = require(r.stockingStandardUnitId());
    if (r.stockingLayerId() == null) return new WriteResult(ssuId, false);
    Map<String, Object> focus = dao.readLayer(r.stockingLayerId());
    if (focus == null) return new WriteResult(ssuId, false);
    List<Map<String, Object>> focusSpecies = dao.speciesRows(r.stockingLayerId());
    for (String code : targets) {
      List<Map<String, Object>> existing = dao.layersOfSu(ssuId).stream()
          .filter(l -> code.equals(l.get("STOCKING_LAYER_CODE"))
              && Long.valueOf(openingId).equals(id(l, "OPENING_ID")))
          .toList();
      if (existing.isEmpty()) {
        List<Object> values = new ArrayList<>();
        for (String c : Amd312Dao.LAYER_COLUMNS) values.add(focus.get(c.toUpperCase(Locale.ROOT)));
        long newId = dao.insertLayer(null, id(focus, "OPENING_ID"), ssuId, code, values, user);
        for (Map<String, Object> s : focusSpecies) dao.copySpecies(newId, s, user);
      } else if (existing.size() == 1) {
        Map<String, Object> target = existing.get(0);
        boolean empty = Amd312Dao.LAYER_COLUMNS.stream()
            .allMatch(c -> target.get(c.toUpperCase(Locale.ROOT)) == null)
            && dao.speciesRows(id(target)).isEmpty();
        if (!empty) {
          throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.layerRecordExists",
              code));
        }
        dao.refillLayer(id(target), code, focus, user);
        for (Map<String, Object> s : focusSpecies) dao.copySpecies(id(target), s, user);
      }
    }
    return new WriteResult(ssuId, false);
  }

  // ── species ─────────────────────────────────────────────────────────

  /**
   * Save Preferred / Acceptable = RESULTS_312_SUB_SPECIES_AMD SAVE: Java
   * validators, the audit event, VALIDATE (same list, then the other list
   * with the label flipped), add or change, the SU flag, the opening touch.
   */
  @Transactional
  public WriteResult saveSpecies(long openingId, boolean preferred, SpeciesSaveRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    OpeningRow o = dao.opening(openingId);
    Amd312FormRules.saveSpecies(preferred, r.silvTreeSpeciesCodeNew(), r.minHeight(), r.stockingLayerCode(),
        o == null ? null : o.approveDate()).throwIfAny();
    audit.startEvent(event(openingId, g, "Stocking species information modified."));
    long layerId = require(r.stockingLayerId());
    String pref = preferred ? "Y" : "N";
    String other = preferred ? "N" : "Y";
    String code = r.silvTreeSpeciesCodeNew();
    String old = nullIfEmpty(r.silvTreeSpeciesCodeOld());
    if (dao.speciesInList(layerId, code, pref, old == null ? "!" : old)) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.species.exists",
          preferred ? "Preferred" : "Acceptable"));
    }
    if (dao.speciesInList(layerId, code, other, null)) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.species.exists",
          preferred ? "Acceptable" : "Preferred"));
    }
    BigDecimal minHeight = bd(r.minHeight(), (preferred ? "Preferred" : "Acceptable") + " Min Height");
    if (r.revisionCount() == null) {
      dao.insertSpecies(layerId, code, pref, minHeight, user);
    } else {
      dao.updateSpecies(layerId, code, r.revisionCount(), pref, minHeight, user);
    }
    Long ssu = flagLayerSu(layerId);
    touch(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssu, false);
  }

  /** Delete Preferred / Acceptable = RESULTS_312_SUB_SPECIES_AMD REMOVE (no species validation). */
  @Transactional
  public WriteResult deleteSpecies(long openingId, SpeciesDeleteRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    audit.startEvent(event(openingId, g, "Stocking species information deleted."));
    long layerId = require(r.stockingLayerId());
    dao.deleteSpecies(layerId, r.silvTreeSpeciesCode(), require(r.revisionCount()));
    Long ssu = flagLayerSu(layerId);
    touch(openingId, r.openingRevisionCount(), user);
    return new WriteResult(ssu, false);
  }

  // ── discard ─────────────────────────────────────────────────────────

  /**
   * Delete Amendment Request = MAINLINE('REMOVE'): a DEL event "Proposed
   * Amendment Deleted.", then with auditing off every *_AMD row, the
   * amendment's history snapshots and its OPENING_AMENDMENT_HISTORY row; then,
   * auditing back on, the opening goes back to APP (revision-checked).
   * Legacy's package also accepted SUB; the button required AMD, enforced
   * here (S9).
   */
  @Transactional
  public WriteResult discard(long openingId, DiscardRequest r, UserContext user) {
    Gate g = begin(openingId, r.keyCheck(), user);
    requireAmd(g);
    audit.startEvent(AuditEventRequest.forOpening(openingId, "DEL", "Proposed Amendment Deleted.", user.userId())
        .withOpeningStatus(g.op().openingStatusCode()).withAmendmentNumber(g.amendmentNumber()));
    AuditContext saved = audit.preserve();
    audit.stop();
    dao.deleteAmendment(openingId, g.amendmentNumber());
    audit.recover(saved);
    if (r.openingRevisionCount() == null) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_312_SS_AMEND_RQST", "REMOVE", "OPENING"));
    }
    dao.reopenAsApproved(openingId, r.openingRevisionCount(), user);
    return new WriteResult(null, false);
  }

  // ── shared steps ────────────────────────────────────────────────────

  /** The write template's begin plus the MAINLINE gate. */
  record Gate(OpeningWriteContext op, int amendmentNumber) {}

  private Gate begin(long openingId, TombstoneKeyCheck keyCheck, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, keyCheck, user);
    Integer n = dao.amendmentNumber(openingId);
    if (n == null) throw statusChanged();
    return new Gate(op, n);
  }

  /** The buttons that legacy enabled only while the opening is AMD (not SUB). */
  private static void requireAmd(Gate g) {
    if (!"AMD".equals(g.op().openingStatusCode())) throw statusChanged();
  }

  private static AuditEventRequest event(long openingId, Gate g, String description) {
    return AuditEventRequest.forOpening(openingId, ACTION, description, g.op().user().userId())
        .withOpeningStatus(g.op().openingStatusCode()).withAmendmentNumber(g.amendmentNumber());
  }

  /** SAVE's REGEN_NO_REGEN_EDIT (old = live obligation) then UPDATE_AUDIT_INFO(...,'AMD'). */
  private void obligationEditAndTouch(long openingId, long ssuId, String newInd, Long openingRevisionCount,
      UserContext user) {
    List<Amd312Milestones.Row> live = dao.milestones(ssuId);
    RuleViolation edit = Amd312Milestones.regenNoRegenEdit(live, Amd312Milestones.obligationInd(live), newInd);
    if (edit != null) throw new BusinessRuleException(edit);
    touch(openingId, openingRevisionCount, user);
  }

  /** RESULTS_OPENING.UPDATE_AUDIT_INFO(opening, user, rev, 'AMD'): in SUB every edit ends with "status changed". */
  private void touch(long openingId, Long openingRevisionCount, UserContext user) {
    if (openingRevisionCount == null) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING"));
    }
    writes.touchOpening(openingId, openingRevisionCount, "AMD", user);
  }

  private Long flagLayerSu(long layerId) {
    Long ssu = dao.layerSu(layerId);
    if (ssu == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.flagSuAmended(ssu, false);
    return ssu;
  }

  /** RESULTS_STANDARDS.CREATE_LAYER_SPP_REGIME_AMD. */
  private void createLayersFromRegime(long openingId, long ssuId, long regimeId, UserContext user) {
    for (Map<String, Object> rl : dao.regimeLayers(regimeId)) {
      List<Object> values = new ArrayList<>();
      for (String c : Amd312Dao.LAYER_COLUMNS) values.add(rl.get(c.toUpperCase(Locale.ROOT)));
      long layerId = dao.insertLayer(null, openingId, ssuId, (String) rl.get("STOCKING_LAYER_CODE"), values, user);
      for (Map<String, Object> s : dao.regimeLayerSpecies(id(rl, "STANDARDS_REGIME_LAYER_ID"))) {
        dao.insertSpecies(layerId, (String) s.get("SILV_TREE_SPECIES_CODE"), (String) s.get("PREFERRED_IND"),
            (BigDecimal) s.get("MIN_HEIGHT"), user);
      }
    }
  }

  /**
   * forceFormats on Save_Su: SU upper-cased, zone upper / subzone lower, max
   * soil disturbance "5" for a new SU left blank, then the inactive
   * obligation group blanked.
   */
  static SuSaveRequest forceFormats(SuSaveRequest r) {
    BecFields b = r.bec() == null ? new BecFields(null, null, null, null, null, null, null) : r.bec();
    BecFields bec = new BecFields(b.bgcZoneCode().toUpperCase(Locale.ROOT), b.bgcSubzoneCode().toLowerCase(Locale.ROOT),
        b.bgcVariant(), b.bgcPhase(), b.becSiteSeriesCd(), b.becSiteSeriesPhaseCd(), b.becSeral());
    String pct = r.maxAllowSoilDistPct();
    if (Amd312FormRules.blank(pct) && r.stockingStandardUnitId() == null) pct = "5";
    String su = r.standardsUnitId() == null ? null : r.standardsUnitId().toUpperCase(Locale.ROOT);
    return Amd312FormRules.clearInactiveObligation(new SuSaveRequest(r.keyCheck(), r.stockingStandardUnitId(),
        r.revisionCountSsua(), r.stockingEcologyId(), r.revisionCountSe(), r.openingRevisionCount(), su,
        r.netArea(), pct, r.standardsRegimeId(), Amd312FormRules.nz(r.regenObligationInd()), r.regenDelayOffsetYrs(),
        r.freeGrowEarlyOffsetYrs(), r.freeGrowLateOffsetYrs(), r.noRegenEarlyOffsetYrs(), r.noRegenLateOffsetYrs(),
        bec));
  }

  private static List<Object> blankLayer() {
    return Arrays.asList(new Object[Amd312Dao.LAYER_COLUMNS.size()]);
  }

  private static BusinessRuleException statusChanged() {
    return new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
  }

  /** A posted id or revision the action needs; missing means the screen data is stale. */
  private static long require(Long v) {
    if (v == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return v;
  }

  private static Long regimeOf(Map<String, Object> row) {
    Object v = row.get("STANDARDS_REGIME_ID");
    return v == null ? null : ((Number) v).longValue();
  }

  private static long id(Map<String, Object> row) {
    return id(row, "STOCKING_LAYER_ID");
  }

  private static long id(Map<String, Object> row, String col) {
    return ((Number) row.get(col)).longValue();
  }

  /** TO_NUMBER of a posted value: blank is NULL. */
  static BigDecimal bd(String s, String label) {
    if (s == null || s.trim().isEmpty()) return null;
    try {
      return new BigDecimal(s.trim());
    } catch (NumberFormatException e) {
      throw new BusinessRuleException(RuleViolation.error("sil.error.usr.numeric.type", label));
    }
  }

  /** TO_NUMBER(p_standards_regime_id) as a regime id (a fraction finds no regime). */
  static Long regimeId(String s) {
    BigDecimal b = bd(s, "Standards ID");
    if (b == null) return null;
    return b.stripTrailingZeros().scale() <= 0 ? b.longValue() : -1L;
  }

  private static String nullIfEmpty(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  private static String text(LocalDate d) {
    return d == null ? "" : d.toString();
  }
}
