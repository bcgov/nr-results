package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311FormRules.LayerForm;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311FormRules.SuForm;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311LayerDao.LayerValues;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao.Derived;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS311 Stocking Standard: Correction / Approved Variation / Minor Amendment / Site Plan Amendment
 * (legacy {@code Results311AppVarAction} + {@code RESULTS_311_APP_VAR}, {@code RESULTS_311_SUB_LAYERS},
 * {@code RESULTS_311_SUB_SPECIES}, {@code RESULTS_COPY_STND_LAYER} 'RESULTS311'; docs/legacy/screens.md S311,
 * docs/legacy/plsql-catalog.md §2.4). Each write follows docs/opening-writes.md §3: key check and write fence,
 * the APP status rule, the button / field locks (S9), the Java validators, the PL/SQL routine with its audit
 * events, the OPENING touch, then the SU history snapshot, and a fresh screen.
 *
 * <p>Register R7: legacy ignored most stale revisions here (SSU, ecology, layer, species); each is now "record
 * modified" and the whole save rolls back.
 */
@Service
public class Su311Service {

  static final String SCREEN = "RESULTS311APPVARACTION";
  static final String IN_AMD_STATUS = "results.web.usr.database.record.openingInAmdStatus";
  static final String FORBIDDEN = "results.error.forbidden";
  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String DELETE_SUCCESS = "results.web.warning.delete.success";
  static final String REG_CHANGE = "results.web.usr.database.record.regChange";
  static final String NO_RECORD = "sil.web.error.usr.noRecord";
  static final String MODIFIED_NO_PARAMS = "sil.web.usr.database.record.modified.no.params";
  /**
   * {@code handleSaveSu} added this after a save with "Include Exhibit A Spatial"; not shown any more: the maps
   * are live (RESULTS335, phase 10) and nothing is rendered.
   */
  static final String EXHIBIT_WAITING = "results.web.warning.save.success.exhibit.waiting";

  static final String ADDED = "Stocking information added.";
  static final String MODIFIED = "Stocking information modified.";
  static final String DELETED = "Stocking information deleted.";
  static final String MIL = "Milestone was modified.";
  static final String DETAILS_MODIFIED = "Opening/related details were modified.";

  private final Su311Dao dao;
  private final Su311LayerDao layers;
  private final Su311MilestoneDao milestones;
  private final Su311ArchiveDao archive;
  private final Su311EditStandard editStandard;
  private final ValidateBgc bgc;
  private final OpeningWriteSupport writes;
  private final AuditService audit;
  private final TombstoneService tombstones;
  private final MessageSource messages;
  private final ExhibitASpatial exhibitA;

  public Su311Service(Su311Dao dao, Su311LayerDao layers, Su311MilestoneDao milestones, Su311ArchiveDao archive,
      Su311EditStandard editStandard, ValidateBgc bgc, OpeningWriteSupport writes, AuditService audit,
      TombstoneService tombstones, MessageSource messages, ExhibitASpatial exhibitA) {
    this.dao = dao;
    this.layers = layers;
    this.milestones = milestones;
    this.archive = archive;
    this.editStandard = editStandard;
    this.bgc = bgc;
    this.writes = writes;
    this.audit = audit;
    this.tombstones = tombstones;
    this.messages = messages;
    this.exhibitA = exhibitA;
  }

  // ── GET ──────────────────────────────────────────────────────────────

  /**
   * The screen ({@code handleGet} + {@code RESULTS_311_APP_VAR.MAINLINE('GET')}): the tombstone view check, the
   * APP status rule (MAINLINE refused every action but GET_COMPARE otherwise), the opening's SUs, and the asked
   * SU (else the first) with its layers and species. An SU id that is not the opening's is legacy's
   * "Another user has modified this data" (the bucket SU no longer matched, back to 310).
   */
  @Transactional(readOnly = true)
  public Su311Views.Screen screen(long openingId, Long ssuId, String mode, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    Su311Mode m = mode(mode);
    Su311Dao.OpeningInfo opening = opening(openingId);
    if (!"APP".equals(opening.statusCode())) throw rule(IN_AMD_STATUS);
    if (ssuId != null && dao.units(openingId).stream().noneMatch(u -> u.stockingStandardUnitId() == ssuId)) {
      throw rule(MODIFIED_NO_PARAMS);
    }
    return load(openingId, ssuId, m, t, opening, null, null, List.of());
  }

  /** {@code processStandardResults}: the picked regime's values ({@code StandardsManager.getStandardsData}). */
  @Transactional(readOnly = true)
  public Su311Views.Regime regime(long openingId, String regimeId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    BigDecimal id = number(regimeId, "newStandardsRegimeId", "Standards ID");
    Su311Views.Regime r = id == null ? null : dao.regime(id);
    return r != null ? r : new Su311Views.Regime(Su311Dao.nz(regimeId), "", "", "", "", "", "", "", "");
  }

  // ── Save_Su ──────────────────────────────────────────────────────────

  /** Add_Su then Save_Su: a new SU (COR / SPA only, spatial not required). */
  @Transactional
  public Su311Views.Screen addSu(long openingId, Su311Requests.SaveSu req, UserContext user) {
    return saveSu(openingId, null, req, user);
  }

  /**
   * Save_Su ({@code handleSaveSu} + MAINLINE('SAVE_SU') + SAVE_SU + SAVE). In order: locks, forceFormats, the
   * Java validators; regime defaults when the regime is new or changed; the SPA amendment number; the
   * "Stocking information added./modified." event (mode, or 197 for a FRPA 197 rollover); edit_standard; SSU,
   * the Exhibit A SU geometry when "Include Exhibit A Spatial" is checked on a woodlot ({@code CREATE_SSU_GEOMETRY},
   * audited under this event), milestones and regime-change audit, ecology, layers/species from the regime; then
   * SAVE (obligation check, MIL event, milestones, empty MIL event removed, OPENING touch); then the history
   * snapshot. SAVE's second {@code CREATE_SSU_GEOMETRY} is not repeated: it re-wrote the same polygon (an
   * unaudited no-change update that only bumped the geometry revision).
   */
  @Transactional
  public Su311Views.Screen saveSu(long openingId, Long ssuId, Su311Requests.SaveSu req, UserContext user) {
    boolean adding = ssuId == null;
    Begin b = begin(openingId, req.keyCheck(), req.mode(), adding ? null : ssuId, user);
    Su311Mode mode = b.mode();
    Su311Dao.OpeningInfo opening = b.opening();
    if (adding && !Su311Locks.addSu(mode, opening.spatialRequired())) throw rule(FORBIDDEN);
    Su311Dao.UnitRow stored = b.unit();
    Derived d = adding ? Derived.NONE : milestones.derive(ssuId);
    Su311Locks.Declared declared = adding ? Su311Locks.Declared.NONE : d.declared();
    String oldRegime = stored == null || stored.standardsRegimeId() == null ? "" : stored.standardsRegimeId().toString();

    String storedObl = adding ? "Y" : (milestones.hasAny(ssuId) ? d.obligation() : "");
    SuForm f = Su311FormRules.forceFormats(locked(req, stored, d, storedObl, mode, declared), adding);
    List<Su311Views.UnitRow> units = dao.units(openingId);
    boolean anySuHasRegime = units.stream().anyMatch(u -> !u.standardsRegimeId().isEmpty());
    String displayOnly = stored == null ? "" : Su311Dao.nz(stored.stdsRegimeIdDisplayOnly());
    throwIfAny(Su311FormRules.saveSu(f, mode, displayOnly, oldRegime, anySuHasRegime, adding,
        bec -> bgc.validate(bec) != null));

    // handleSaveSu (:384-414): a new or changed regime refreshes the obligation and offsets from the regime.
    String newRegimeText = f.newStandardsRegimeId().trim();
    if (!newRegimeText.isEmpty() && (adding || !newRegimeText.equals(oldRegime))) {
      f = regimeDefaults(f, number(newRegimeText, "newStandardsRegimeId", "Standards ID"), declared);
    }
    BigDecimal newRegime = number(f.newStandardsRegimeId(), "newStandardsRegimeId", "Standards ID");
    BigDecimal oldRegimeId = stored == null || stored.standardsRegimeId() == null ? null
        : BigDecimal.valueOf(stored.standardsRegimeId());

    Integer amd = amendment(mode, req.amendmentNumber(), openingId, user);
    String code = rollover197(mode, newRegime, oldRegimeId) ? "197" : mode.name();
    audit.startEvent(AuditEventRequest.forOpening(openingId, code, adding ? ADDED : MODIFIED, user.userId())
        .withOpeningStatus(b.status()).withAmendmentNumber(amd));

    String su = f.standardsUnitId();
    BigDecimal net = number(f.netArea(), "netArea", "Net Area To be Reforested");
    BigDecimal soil = number(f.maxAllowSoilDistPct(), "maxAllowSoilDistPct", "Max Soil Disturbance");
    Su311EditStandard.Result es = editStandard.check(new Su311EditStandard.Input(openingId, ssuId, su, soil, f.bec(),
        newRegime, net, clientNumber(b.tombstone()), mode), opening, user);
    throwIfAny(es.violations());
    BecFields bec = es.bec();

    // "Include Exhibit A Spatial": shown (and so posted) only for a woodlot category (displayExhibitASpatial).
    boolean includeExhibitA = "Y".equals(req.includeExhibitAInd()) && exhibitAShown(opening);
    long id;
    boolean regimeChanged = false;
    if (adding) {
      id = dao.insertSsu(openingId, su, newRegime, net, soil, user);
      if (includeExhibitA) exhibitA.createSsuGeometry(openingId, id, user.userId());
      milestones.createMilestones(openingId, id, EditKeys.longOf(newRegime), user);
      dao.insertEcology(openingId, id, bec, user);
    } else {
      id = ssuId;
      String oldObl = milestones.obligation(id);
      regimeChanged = newRegime != null && (oldRegimeId == null || newRegime.compareTo(oldRegimeId) != 0);
      dao.updateSsu(id, revision(req.revisionCountSsu()), su, newRegime, net, soil, mode != Su311Mode.COR, user);
      if (includeExhibitA) exhibitA.createSsuGeometry(openingId, id, user.userId());
      if (regimeChanged) {
        regimeMilestones(openingId, id, newRegime, oldObl, d, user);
        audit.auditRegimeChange(openingId, EditKeys.longOf(newRegime), EditKeys.longOf(oldRegimeId),
            rollover197(mode, newRegime, oldRegimeId) ? "197" : mode.name(), null, "N", user.userId(), false);
      }
      if (stored.stockingEcologyId() != null) {
        dao.updateEcology(id, revision(req.revisionCountSe()), bec, user);
      }
      // No STOCKING_ECOLOGY row: legacy's keyed UPDATE matched nothing and the BEC was not stored (kept).
    }
    if (adding || regimeChanged) {
      layers.removeSu(id);
      if (newRegime != null) {
        layers.createForRegime(openingId, id, newRegime.longValue(), user);
      } else {
        layers.createNoRegime(openingId, id, user);
      }
    }
    saveObligations(openingId, id, f, req.openingRevisionCount(), user);
    audit.stop();
    archive.archive(openingId, archiveCode(mode, newRegime, oldRegimeId), amd, user.userId());

    List<UiMessage> msgs = new ArrayList<>();
    if (!oldRegime.equals(newRegimeText)) msgs.add(UiMessage.info(text(REG_CHANGE)));
    msgs.add(UiMessage.info(text(SAVE_SUCCESS)));
    Su311Mode after = mode.upgradedFor(newRegime == null ? "" : newRegime.toPlainString());
    return load(openingId, id, after, b.tombstone(), opening(openingId), amd, null, msgs);
  }

  /**
   * RESULTS_311_APP_VAR.SAVE as SAVE_SU calls it: the obligation-change check against the milestones as they now
   * are, a MIL event ("Milestone was modified.", status read from OPENING) around UPDATE_SU_MILESTONES with the
   * screen values, the MIL event deleted when it got no details, then {@code UPDATE_AUDIT_INFO}. SAVE's own SSU
   * change used the pre-save revision and so updated nothing on this path; it is not repeated.
   */
  void saveObligations(long openingId, long ssu, SuForm f, Long openingRevisionCount, UserContext user) {
    String oldObl = milestones.obligation(ssu);
    String newObl = EditKeys.nul(f.regenObligationInd());
    RuleViolation v = milestones.regenNoRegenEdit(ssu, oldObl, newObl);
    if (v != null) throw new BusinessRuleException(v);
    audit.stop();
    AuditContext mil = audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", MIL, user.userId()));
    milestones.updateSuMilestones(openingId, ssu, newObl, oldObl, integer(f.regenDelayOffsetYrs()),
        integer(f.freeGrowEarlyOffsetYrs()), integer(f.freeGrowLateOffsetYrs()), integer(f.noRegenEarlyOffsetYrs()),
        integer(f.noRegenLateOffsetYrs()), user);
    audit.deleteEmptyEvent(mil.eventId());
    writes.touchOpening(openingId, revision(openingRevisionCount), user);
  }

  /**
   * SAVE_SU on a regime change: UPDATE_SU_MILESTONES with the regime's obligation and offsets, except that a
   * declared RG or NR keeps the stored regen delay and No Regen offsets (PT#29073).
   */
  void regimeMilestones(long openingId, long ssu, BigDecimal regime, String oldObl, Derived d, UserContext user) {
    Su311Views.Regime r = dao.regime(regime);
    Integer delay = r == null ? null : integer(r.regenDelayOffsetYrs());
    Integer nrE = r == null ? null : integer(r.noRegenEarlyOffsetYrs());
    Integer nrL = r == null ? null : integer(r.noRegenLateOffsetYrs());
    if (d.regenDeclared() != null || d.nrDeclared() != null) {
      delay = d.regenDelay();
      nrE = d.nrEarly();
      nrL = d.nrLate();
    }
    milestones.updateSuMilestones(openingId, ssu, r == null ? null : EditKeys.nul(r.regenObligationInd()), oldObl,
        delay, r == null ? null : integer(r.freeGrowEarlyOffsetYrs()),
        r == null ? null : integer(r.freeGrowLateOffsetYrs()), nrE, nrL, user);
  }

  // ── Delete_Su ────────────────────────────────────────────────────────

  /**
   * Delete_Su (MAINLINE('REMOVE_SU')): FG declared; REMOVE_EDITS (status, forest cover); the "Stocking
   * information deleted." event; REMOVE (milestones and their comment links, species, layers, rationale links,
   * ecology, the SU geometry with its audit, SSU at its revision, OPENING touch); a MIL "Milestone was modified." event (left empty, as legacy);
   * the history snapshot. Then the SU after the deleted one is shown (the first when it was the last).
   */
  @Transactional
  public Su311Views.Screen deleteSu(long openingId, long ssuId, Su311Requests.DeleteSu req, UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    if (!Su311Locks.deleteSu(mode, b.opening().spatialRequired())) throw rule(FORBIDDEN);
    List<Su311Views.UnitRow> before = dao.units(openingId);
    Integer amd = amendment(mode, req.amendmentNumber(), openingId, user);
    if (dao.freeGrowingDeclared(ssuId)) throw rule("results.web.usr.database.record.cannot.deleteSU.milestone.FG");
    if (!Set.of("APP", "AMD").contains(b.status())) throw rule("results.web.usr.database.record.deleteSUStatus");
    if (dao.hasForestCover(ssuId)) throw rule("results.web.usr.database.record.deleteSUChildFC");

    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), DELETED, user.userId())
        .withOpeningStatus(b.status()).withAmendmentNumber(amd));
    milestones.removeSu(ssuId);
    layers.removeSu(ssuId);
    dao.removeSu(ssuId, revision(req.revisionCountSsu()), req.revisionCountSe());
    writes.touchOpening(openingId, revision(req.openingRevisionCount()), user);
    audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", MIL, user.userId()).withOpeningStatus(b.status()));
    audit.stop();
    archive.archive(openingId, mode.name(), amd, user.userId());

    return load(openingId, nextAfter(before, ssuId), mode, b.tombstone(), opening(openingId), null, null,
        List.of(UiMessage.info(text(DELETE_SUCCESS))));
  }

  /** {@code displayExhibitASpatial}: the box shows for a category ending in 'WL' (woodlot). */
  static boolean exhibitAShown(Su311Dao.OpeningInfo opening) {
    String category = opening.openCategoryCode();
    return category != null && category.endsWith("WL");
  }

  /**
   * The SU shown after a delete: the one after the deleted SU, or the first when it was the last (the intent of
   * {@code handleDeleteSu} :517-534, whose {@code Integer.parseInt(offset + 1)} concatenated strings and failed).
   */
  static Long nextAfter(List<Su311Views.UnitRow> before, long deleted) {
    for (int i = 0; i < before.size(); i++) {
      if (before.get(i).stockingStandardUnitId() == deleted) {
        if (i + 1 < before.size()) return before.get(i + 1).stockingStandardUnitId();
        return i > 0 ? before.get(0).stockingStandardUnitId() : null;
      }
    }
    return null;
  }

  // ── Save Comment ─────────────────────────────────────────────────────

  /**
   * Save Comment (MAINLINE('SAVE_COMMENT')): blank text with no comment held does nothing (legacy skipped the
   * call); else RESULTS_UPSERT_RATIONALE_CMT, the SSU's UPDATE_AUDIT_INFO at its revision, and the history
   * snapshot. No audit event.
   */
  @Transactional
  public Su311Views.Screen saveComment(long openingId, long ssuId, Su311Requests.SaveComment req, UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    throwIfAny(Su311FormRules.saveComment(mode, req.commentText()));
    String text = req.commentText() == null ? "" : req.commentText();
    if (text.isEmpty() && req.silvicultureCommentId() == null) {
      return load(openingId, ssuId, mode, b.tombstone(), b.opening(), null, null, List.of());
    }
    Integer amd = amendment(mode, req.amendmentNumber(), openingId, user);
    Long commentId = dao.upsertRationale(ssuId, text, req.silvicultureCommentId(), user);
    dao.touchSsu(ssuId, req.revisionCountSsu(), user);
    archive.archive(openingId, mode.name(), amd, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), null, commentId,
        List.of(UiMessage.info(text(SAVE_SUCCESS))));
  }

  // ── layers ───────────────────────────────────────────────────────────

  /**
   * Save Layer (RESULTS_311_SUB_LAYERS SAVE): validators; the SPA amendment number; the "Opening/related details
   * were modified." event; the layer added (no revision) or changed; SSU variance 'Y' unless COR with its revision
   * bumped; OPENING touch; history snapshot.
   */
  @Transactional
  public Su311Views.Screen saveLayer(long openingId, long ssuId, String code, Su311Requests.SaveLayer req,
      UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    if (!Su311Locks.saveChild(mode) || !layerCode(code)) throw rule(FORBIDDEN);
    LayerForm form = new LayerForm(req.targetStocking(), req.minHorizontalDistance(), req.minPrefStockingStandard(),
        req.minStockingStandard(), req.residualBasalArea(), req.minPostSpacing(), req.maxPostSpacing(),
        req.maxConifer(), req.hghtRelativeToComp(), req.treeSizeUnitCode());
    throwIfAny(Su311FormRules.saveLayer(form));
    Map<String, Object> layer = layerOf(ssuId, code);
    if (req.revisionCount() == null ? layer != null : layer == null || !sameId(layer, req.stockingLayerId())) {
      throw new BusinessRuleException(RevisionCheck.modified2());
    }
    Integer amd = amendment(mode, req.amendmentNumber(), openingId, user);
    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), DETAILS_MODIFIED, user.userId())
        .withOpeningStatus(b.status()).withAmendmentNumber(amd));
    LayerValues v = new LayerValues(number(form.targetStocking(), "targetStocking", "Well Spaced Trees (Target)"),
        number(form.residualBasalArea(), "residualBasalArea", "Residual Basal Area"),
        number(form.minHorizontalDistance(), "minHorizontalDistance", "Well Spaced Trees (Min Horiz)"),
        number(form.minPrefStockingStandard(), "minPrefStockingStandard", "Well Spaced Trees (Min Pref)"),
        number(form.minPostSpacing(), "minPostSpacing", "Post Spacing Density (Min)"),
        number(form.minStockingStandard(), "minStockingStandard", "Well Spaced Trees (Min)"),
        number(form.maxPostSpacing(), "maxPostSpacing", "Post Spacing Density (Max)"),
        number(form.maxConifer(), "maxConifer", "Max Coniferous"),
        number(form.hghtRelativeToComp(), "hghtRelativeToComp", "Height Relative to Comp"),
        EditKeys.nul(form.treeSizeUnitCode()));
    if (layer == null) {
      layers.insertLayer(openingId, ssuId, code, v, user);
    } else {
      layers.updateLayer(id(layer), req.revisionCount(), v, user);
    }
    dao.markVariance(ssuId, mode == Su311Mode.COR, true);
    writes.touchOpening(openingId, revision(req.openingRevisionCount()), user);
    audit.stop();
    archive.archive(openingId, mode.name(), amd, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), amd, null,
        List.of(UiMessage.info(text(SAVE_SUCCESS))));
  }

  /**
   * Delete Layer (RESULTS_311_SUB_LAYERS REMOVE): no species may remain; the layer's ten values are blanked (the
   * row stays); SSU variance; OPENING touch; history snapshot. Legacy sent no amendment number here.
   */
  @Transactional
  public Su311Views.Screen deleteLayer(long openingId, long ssuId, String code, Su311Requests.DeleteLayer req,
      UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    if (!Su311Locks.saveChild(mode)) throw rule(FORBIDDEN);
    Map<String, Object> layer = layerOf(ssuId, code);
    if (layer == null || !sameId(layer, req.stockingLayerId())) throw new BusinessRuleException(RevisionCheck.modified2());
    int[] counts = layers.speciesCounts(id(layer));
    throwIfAny(Su311FormRules.deleteLayer(counts[0], counts[1]));
    Integer amd = amendment(mode, null, openingId, user);
    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), DETAILS_MODIFIED, user.userId())
        .withOpeningStatus(b.status()).withAmendmentNumber(amd));
    layers.updateLayer(id(layer), revision(req.revisionCount()), LayerValues.EMPTY, user);
    dao.markVariance(ssuId, mode == Su311Mode.COR, true);
    writes.touchOpening(openingId, revision(req.openingRevisionCount()), user);
    audit.stop();
    archive.archive(openingId, mode.name(), amd, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), null, null,
        List.of(UiMessage.info(text(DELETE_SUCCESS))));
  }

  /**
   * Convert To Multi / Convert To Single (RESULTS_311_SUB_LAYERS CONVERT_LAYERS): an event with no description
   * (legacy's uninitialised variable), {@code convert_layers}, OPENING touch, history snapshot.
   */
  @Transactional
  public Su311Views.Screen convertLayers(long openingId, long ssuId, Su311Requests.ConvertLayers req,
      UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    if (!Su311Locks.saveChild(mode)) throw rule(FORBIDDEN);
    boolean ownLayer = req.stockingLayerId() != null
        && layers.layers(ssuId).stream().anyMatch(l -> sameId(l, req.stockingLayerId()));
    if (!ownLayer) throw new BusinessRuleException(RevisionCheck.modified2());
    Integer amd = amendment(mode, null, openingId, user);
    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), null, user.userId())
        .withOpeningStatus(b.status()).withAmendmentNumber(amd));
    RuleViolation v = layers.convert(openingId, ssuId, user);
    if (v != null) throw new BusinessRuleException(v);
    writes.touchOpening(openingId, revision(req.openingRevisionCount()), user);
    audit.stop();
    archive.archive(openingId, mode.name(), amd, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), null, null,
        List.of(UiMessage.info(text(SAVE_SUCCESS))));
  }

  /**
   * Copy Layers (RESULTS_COPY_STND_LAYER 'RESULTS311'): validators; an "Opening/related details were modified."
   * event without amendment number; {@code copy_layers_311}; history snapshot (no amendment number). No SSU
   * variance or OPENING change, as legacy. The status rule and the target check are server-side only.
   */
  @Transactional
  public Su311Views.Screen copyLayers(long openingId, long ssuId, Su311Requests.CopyLayers req, UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    List<String> targets = req.copyToLayers() == null ? List.of() : List.copyOf(req.copyToLayers());
    if (targets.stream().anyMatch(t -> !Set.of("1", "2", "3", "4").contains(t))) throw rule(FORBIDDEN);
    Map<String, Object> focus = req.stockingLayerId() == null ? null
        : layers.layers(ssuId).stream().filter(l -> sameId(l, req.stockingLayerId())).findFirst().orElse(null);
    if (focus == null) throw new BusinessRuleException(RevisionCheck.modified2());
    throwIfAny(Su311FormRules.copyLayers(targets, b.opening().approveDate(),
        layers.speciesWithoutHeight(id(focus))));
    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), DETAILS_MODIFIED, user.userId())
        .withOpeningStatus(b.status()));
    RuleViolation v = layers.copy311(openingId, ssuId, id(focus), targets, user);
    if (v != null) throw new BusinessRuleException(v);
    audit.stop();
    archive.archive(openingId, mode.name(), null, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), null, null,
        List.of(UiMessage.info(text(SAVE_SUCCESS))));
  }

  // ── species ──────────────────────────────────────────────────────────

  /**
   * Save Preferred / Save Acceptable (RESULTS_311_SUB_SPECIES SAVE): validators; SPA amendment number; the
   * event (whatever the status); the duplicate check; add (no revision) or change; SSU variance (no revision
   * bump); OPENING touch; history snapshot.
   */
  @Transactional
  public Su311Views.Screen saveSpecies(long openingId, long ssuId, String code, boolean preferred,
      Su311Requests.SaveSpecies req, UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    if (!Su311Locks.saveChild(mode)) throw rule(FORBIDDEN);
    Map<String, Object> layer = layerOf(ssuId, code);
    if (layer == null || !sameId(layer, req.stockingLayerId())) throw new BusinessRuleException(RevisionCheck.modified2());
    String species = req.silvTreeSpeciesCodeNew() == null ? "" : req.silvTreeSpeciesCodeNew();
    throwIfAny(Su311FormRules.saveSpecies(preferred, code, species, req.minHeight(), b.opening().approveDate()));
    String ind = preferred ? "Y" : "N";
    Integer amd = amendment(mode, req.amendmentNumber(), openingId, user);
    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), DETAILS_MODIFIED, user.userId())
        .withOpeningStatus(b.status()).withAmendmentNumber(amd));
    RuleViolation dup = layers.validateSpecies(id(layer), species, ind,
        req.revisionCount() == null ? null : req.silvTreeSpeciesCodeOld());
    if (dup != null) throw new BusinessRuleException(dup);
    BigDecimal height = number(req.minHeight(), "minHeight", (preferred ? "Preferred" : "Acceptable") + " Min Height");
    if (req.revisionCount() == null) {
      layers.insertSpecies(id(layer), species, height, ind, user);
    } else {
      layers.updateSpecies(id(layer), species, height, ind, req.revisionCount(), user);
    }
    dao.markVariance(ssuId, mode == Su311Mode.COR, false);
    writes.touchOpening(openingId, revision(req.openingRevisionCount()), user);
    audit.stop();
    archive.archive(openingId, mode.name(), amd, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), amd, null,
        List.of(UiMessage.info(text(SAVE_SUCCESS))));
  }

  /** Delete Preferred / Delete Acceptable (RESULTS_311_SUB_SPECIES REMOVE); legacy sent no amendment number. */
  @Transactional
  public Su311Views.Screen deleteSpecies(long openingId, long ssuId, String code, boolean preferred,
      Su311Requests.DeleteSpecies req, UserContext user) {
    Begin b = begin(openingId, req.keyCheck(), req.mode(), ssuId, user);
    Su311Mode mode = b.mode();
    if (!Su311Locks.saveChild(mode)) throw rule(FORBIDDEN);
    Map<String, Object> layer = layerOf(ssuId, code);
    if (layer == null || !sameId(layer, req.stockingLayerId())) throw new BusinessRuleException(RevisionCheck.modified2());
    Integer amd = amendment(mode, null, openingId, user);
    audit.startEvent(AuditEventRequest.forOpening(openingId, mode.name(), DETAILS_MODIFIED, user.userId())
        .withAmendmentNumber(amd));
    layers.deleteSpecies(id(layer), req.silvTreeSpeciesCode(), revision(req.revisionCount()));
    dao.markVariance(ssuId, mode == Su311Mode.COR, false);
    writes.touchOpening(openingId, revision(req.openingRevisionCount()), user);
    audit.stop();
    archive.archive(openingId, mode.name(), amd, user.userId());
    return load(openingId, ssuId, mode, b.tombstone(), opening(openingId), null, null,
        List.of(UiMessage.info(text(DELETE_SUCCESS))));
  }

  // ── shared steps ─────────────────────────────────────────────────────

  /** What every write starts from. {@code unit} is null for an SU being added. */
  record Begin(Su311Mode mode, String status, Su311Dao.OpeningInfo opening, Su311Dao.UnitRow unit,
      Tombstone tombstone) {}

  /**
   * Template steps 3-4: key check and write fence; MAINLINE's APP rule; the SU must be the opening's (legacy keyed
   * by id only, register R33-like); the effective mode (a MIN SU with a regime is SPA).
   */
  Begin begin(long openingId, TombstoneKeyCheck kc, String modeText, Long ssuId, UserContext user) {
    Su311Mode mode = mode(modeText);
    OpeningWriteSupport.OpeningWriteContext op = writes.begin(openingId, kc, user);
    if (!"APP".equals(op.openingStatusCode())) throw rule(IN_AMD_STATUS);
    Su311Dao.UnitRow unit = null;
    if (ssuId != null) {
      unit = dao.unit(openingId, ssuId);
      if (unit == null) throw new BusinessRuleException(RevisionCheck.modified2());
      mode = mode.upgradedFor(unit.standardsRegimeId() == null ? "" : unit.standardsRegimeId().toString());
    }
    return new Begin(mode, op.openingStatusCode(), opening(openingId), unit, tombstones.get(openingId, user));
  }

  /**
   * MAINLINE step 4 (and the sub-packages'): in SPA a save without an amendment number gets one from
   * {@code create_amendment_history}; otherwise the number is NULL.
   */
  Integer amendment(Su311Mode mode, Integer posted, long openingId, UserContext user) {
    if (mode != Su311Mode.SPA) return null;
    return posted != null ? posted : archive.createAmendmentHistory(openingId, user.userId());
  }

  /**
   * The audit code of SAVE_SU's event and regime-change audit: 197 for MIN with a new FRPA 197 regime replacing a
   * non-197 one, or SPA with a 197 regime replacing one without FSPs.
   */
  boolean rollover197(Su311Mode mode, BigDecimal regime, BigDecimal old) {
    if (!dao.isElection197(regime)) return false;
    if (mode == Su311Mode.MIN) return !dao.isElection197(old);
    if (mode == Su311Mode.SPA) return dao.fspIds(old).isEmpty();
    return false;
  }

  /** MAINLINE's archive code (PT 45001): any non-SPA mode qualifies for 197 here, not only MIN. */
  String archiveCode(Su311Mode mode, BigDecimal regime, BigDecimal old) {
    if (dao.isElection197(regime)) {
      if (mode != Su311Mode.SPA && !dao.isElection197(old)) return "197";
      if (mode == Su311Mode.SPA && dao.fspIds(old).isEmpty()) return "197";
    }
    return mode.name();
  }

  /**
   * The form as legacy received it: a disabled input was not posted, so the stored value stayed (S9: enforced).
   */
  static SuForm locked(Su311Requests.SaveSu req, Su311Dao.UnitRow stored, Derived d, String storedObl,
      Su311Mode mode, Su311Locks.Declared declared) {
    boolean child = Su311Locks.childPanels(mode);
    String storedSu = stored == null ? "" : Su311Dao.nz(stored.standardsUnitId());
    String storedSoil = stored == null ? "" : Su311Dao.text(stored.maxAllowSoilDistPct());
    String storedRegime = stored == null || stored.standardsRegimeId() == null ? ""
        : stored.standardsRegimeId().toString();
    BecFields bec = req.bec() == null ? new BecFields("", "", "", "", "", "", "") : req.bec();
    return new SuForm(
        child ? nz(req.standardsUnitId()) : storedSu,
        nz(req.netArea()),
        child ? nz(req.maxAllowSoilDistPct()) : storedSoil,
        Su311Locks.standardsRegimeId(mode, declared) ? nz(req.newStandardsRegimeId()) : storedRegime,
        bec,
        Su311Locks.offsetRadios(mode, declared) ? nz(req.regenObligationInd()) : storedObl,
        Su311Locks.regenOffset(mode, declared) ? nz(req.regenDelayOffsetYrs()) : txt(d.regenDelay()),
        Su311Locks.regenEarlyLate(mode, declared) ? nz(req.freeGrowEarlyOffsetYrs()) : txt(d.fgEarly()),
        Su311Locks.regenEarlyLate(mode, declared) ? nz(req.freeGrowLateOffsetYrs()) : txt(d.fgLate()),
        Su311Locks.noRegenEarlyLate(mode, declared) ? nz(req.noRegenEarlyOffsetYrs()) : txt(d.nrEarly()),
        Su311Locks.noRegenEarlyLate(mode, declared) ? nz(req.noRegenLateOffsetYrs()) : txt(d.nrLate()));
  }

  /**
   * handleSaveSu's copy of the regime ({@code StandardsManager.getStandardsData}): Free Growing and No Regen
   * offsets and the obligation indicator; the regen delay only when RG is not declared. An unknown regime gives
   * blanks (edit_ssid then reports it).
   */
  SuForm regimeDefaults(SuForm f, BigDecimal regimeId, Su311Locks.Declared declared) {
    Su311Views.Regime r = regimeId == null ? null : dao.regime(regimeId);
    if (r == null) r = new Su311Views.Regime("", "", "", "", "", "", "", "", "");
    return new SuForm(f.standardsUnitId(), f.netArea(), f.maxAllowSoilDistPct(), f.newStandardsRegimeId(), f.bec(),
        r.regenObligationInd(), declared.rg() ? f.regenDelayOffsetYrs() : r.regenDelayOffsetYrs(),
        r.freeGrowEarlyOffsetYrs(), r.freeGrowLateOffsetYrs(), r.noRegenEarlyOffsetYrs(), r.noRegenLateOffsetYrs());
  }

  // ── screen ───────────────────────────────────────────────────────────

  Su311Views.Screen load(long openingId, Long ssuId, Su311Mode mode, Tombstone t, Su311Dao.OpeningInfo opening,
      Integer amd, Long commentId, List<UiMessage> msgs) {
    List<Su311Views.UnitRow> units = dao.units(openingId);
    Long shown = ssuId;
    if (shown == null && !units.isEmpty()) shown = units.get(0).stockingStandardUnitId();
    Su311Views.Unit unit = null;
    if (shown != null) {
      Su311Dao.UnitRow u = dao.unit(openingId, shown);
      if (u != null) unit = unit(u);
    }
    Su311Mode effective = unit == null ? mode : mode.upgradedFor(unit.standardsRegimeId());
    List<UiMessage> all = new ArrayList<>(msgs);
    if (unit == null) all.add(UiMessage.info(text(NO_RECORD)));
    String orgUnitNo = t == null ? "" : t.keys().orgUnitNo();
    return new Su311Views.Screen(openingId, effective.name(), effective.slug(), effective.title(),
        opening.statusCode(), opening.revisionCount(), opening.approveDate(), opening.spatialRequired(),
        opening.openCategoryCode(), dao.orgUnitName(orgUnitNo), t == null ? "" : t.clientName(), units, unit, amd,
        commentId, List.copyOf(all));
  }

  Su311Views.Unit unit(Su311Dao.UnitRow u) {
    Derived d = milestones.derive(u.ssuId());
    BigDecimal regime = u.standardsRegimeId() == null ? null : BigDecimal.valueOf(u.standardsRegimeId());
    boolean hasMilestones = milestones.hasAny(u.ssuId());
    List<Su311Views.Layer> ls = new ArrayList<>();
    for (Map<String, Object> l : layers.layers(u.ssuId())) {
      long id = id(l);
      ls.add(new Su311Views.Layer(id, (String) l.get("STOCKING_LAYER_CODE"), t(l, "TARGET_STOCKING"),
          t(l, "MIN_HORIZONTAL_DISTANCE"), t(l, "MIN_PREF_STOCKING_STANDARD"), t(l, "MIN_STOCKING_STANDARD"),
          t(l, "RESIDUAL_BASAL_AREA"), t(l, "MIN_POST_SPACING"), t(l, "MAX_POST_SPACING"), t(l, "MAX_CONIFER"),
          t(l, "HGHT_RELATIVE_TO_COMP"), Su311Dao.nz((String) l.get("TREE_SIZE_UNIT_CODE")),
          ((Number) l.get("REVISION_COUNT")).longValue(), layers.species(id, "Y"), layers.species(id, "N")));
    }
    return new Su311Views.Unit(u.ssuId(), Su311Dao.nz(u.standardsUnitId()), Su311Dao.text(u.netArea()),
        Su311Dao.nz(u.expiryDate()), Su311Dao.text(u.maxAllowSoilDistPct()), Su311Dao.nz(u.commentYn()),
        dao.fspLinks(regime), regime == null ? "" : regime.toPlainString(), Su311Dao.nz(u.standardsRegimeName()),
        Su311Dao.nz(u.varianceInd()), Su311Dao.nz(u.standardsObjective()), Su311Dao.nz(u.geographicDescription()),
        Su311Dao.nz(u.additionalStandards()), u.bec(), hasMilestones ? d.obligation() : "",
        txt(d.regenDelay()), txt(d.fgEarly()), txt(d.fgLate()), txt(d.nrEarly()), txt(d.nrLate()),
        Su311Dao.nz(d.regenDeclared()), Su311Dao.nz(d.fgDeclared()), Su311Dao.nz(d.nrDeclared()),
        u.revisionCount(), u.stockingEcologyId(), u.revisionCountSe(), Su311Dao.nz(u.stdsRegimeIdDisplayOnly()),
        Su311Dao.nz(u.regenDate()), ls);
  }

  // ── helpers ──────────────────────────────────────────────────────────

  private Su311Dao.OpeningInfo opening(long openingId) {
    Su311Dao.OpeningInfo o = dao.opening(openingId);
    if (o == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return o;
  }

  private Map<String, Object> layerOf(long ssuId, String code) {
    if (!layerCode(code)) throw rule(FORBIDDEN);
    return layers.layers(ssuId).stream().filter(l -> code.equals(l.get("STOCKING_LAYER_CODE"))).findFirst()
        .orElse(null);
  }

  static boolean layerCode(String code) {
    return Set.of("I", "1", "2", "3", "4").contains(code);
  }

  private static boolean sameId(Map<String, Object> layer, Long id) {
    return id != null && id(layer) == id;
  }

  private static long id(Map<String, Object> layer) {
    return ((Number) layer.get("STOCKING_LAYER_ID")).longValue();
  }

  /** The SU's client for edit_ssid: legacy passed the tombstone's {@code P_CLIENT_NUMBER} (the opening's). */
  private static String clientNumber(Tombstone t) {
    return t == null ? "" : t.keys().clientNumber();
  }

  static Su311Mode mode(String text) {
    Su311Mode m = Su311Mode.of(text);
    if (m == null) throw new IllegalArgumentException("Unknown RESULTS311 mode: " + text);
    return m;
  }

  /** A posted revision count; a missing one cannot match ("record modified"). */
  static long revision(Long rc) {
    if (rc == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return rc;
  }

  /** Oracle {@code TO_NUMBER} of a value the validators accepted; '' is NULL; Java-only forms are a format error. */
  static BigDecimal number(String s, String field, String label) {
    if (s == null || s.trim().isEmpty()) return null;
    try {
      return new BigDecimal(s.trim());
    } catch (NumberFormatException e) {
      throw new BusinessRuleException(RuleViolation.fieldError(field, "sil.error.usr.numeric.float.type", label));
    }
  }

  static Integer integer(String s) {
    if (s == null || s.trim().isEmpty()) return null;
    return new BigDecimal(s.trim()).intValue();
  }

  private static String txt(Integer i) {
    return i == null ? "" : i.toString();
  }

  private static String t(Map<String, Object> row, String col) {
    return Su311Dao.text(Su311LayerDao.bd(row.get(col)));
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private static void throwIfAny(List<RuleViolation> v) {
    if (!v.isEmpty()) throw new BusinessRuleException(v);
  }

  private static BusinessRuleException rule(String key) {
    return new BusinessRuleException(RuleViolation.error(key));
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  /** Small conversions shared by the steps. */
  static final class EditKeys {
    private EditKeys() {}

    static Long longOf(BigDecimal b) {
      return b == null ? null : b.longValue();
    }

    static String nul(String s) {
      return s == null || s.isEmpty() ? null : s;
    }
  }
}
