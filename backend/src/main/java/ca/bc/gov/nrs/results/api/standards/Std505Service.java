package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentNames;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Regime;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Header;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Layers;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.upload.ScannedUpload;
import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import ca.bc.gov.nrs.results.api.upload.UploadPolicy;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * RESULTS505 Standards Proposal ({@code Results505StdsProposalAction} on {@code /results505StdsProposalAction};
 * docs/legacy/screens.md "S505 Standards Proposal") and the RESULTS205 Copy / Save it served when entered from
 * RESULTS501 (screens.md "RESULTS205 Standards Proposal", Buttons: Copy, Save).
 *
 * <p>Every action enforces the {@code StandardsButtonManager} rule of its button server-side (legacy only disabled
 * the button), then the {@code StandardsValidationManager} validators, then the package logic in Java with the
 * audit rows. One transaction per action; a revision conflict throws and rolls back (register R7).
 */
@Service
public class Std505Service {

  public static final String SCREEN = "RESULTS505STDSPROPOSALACTION";
  static final String PKG = StandardsRegimeDecisions.PKG;
  static final String LAYERS_PKG = "RESULTS_505_SUB_LAYERS";
  static final String SPECIES_PKG = "RESULTS_505_SUB_SPECIES";
  static final String TABLE = StandardsRegimeDecisions.TABLE;
  static final String FSP_AMD_NUM_ACTION = "RESULTS_FSP_AMD_NUM";

  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String DELETE_SUCCESS = "results.web.warning.delete.success";
  static final String COPY_SUCCESS = "results.web.warning.copy.success";
  static final String SAVE_REFUSED = "results.standards.save.notAllowed";
  static final String COPY_REFUSED = "results.standards.copy.notAllowed";
  static final String DELETE_REFUSED = "results.standards.delete.notAllowed";
  static final String LAYER_REFUSED = "results.standards.layer.notAllowed";
  static final String LAYER_NOT_AVAILABLE = "results.standards.layer.notAvailable";
  static final String DELETE_REFERENCED = "results.standards.delete.referenced";
  static final String DETAILS_MODIFIED = "Standard/related details were modified.";

  static final Set<String> MULTI_CODES = Set.of("1", "2", "3", "4");

  private final StandardsRegimeReader reader;
  private final StandardsRegimeDao regimes;
  private final Std505Dao dao;
  private final StandardsRegimeDecisions decisions;
  private final AuditService audit;
  private final WebadeActions webade;
  private final CodeListService codeLists;
  private final ValidateBgc validateBgc;
  private final UploadGuard uploads;
  private final StoredObjects stored;
  private final MessageSource messages;

  public Std505Service(StandardsRegimeReader reader, StandardsRegimeDao regimes, Std505Dao dao,
      StandardsRegimeDecisions decisions, AuditService audit, WebadeActions webade, CodeListService codeLists,
      ValidateBgc validateBgc, UploadGuard uploads, StoredObjects stored, MessageSource messages) {
    this.reader = reader;
    this.regimes = regimes;
    this.dao = dao;
    this.decisions = decisions;
    this.audit = audit;
    this.webade = webade;
    this.codeLists = codeLists;
    this.validateBgc = validateBgc;
    this.uploads = uploads;
    this.stored = stored;
    this.messages = messages;
  }

  /** The signed-in caller: token roles and their WebADE grants. */
  public Caller caller(UserContext user) {
    var roles = RequestUtil.getCanonicalRoles();
    return new Caller(user, roles, a -> webade.canPerform(roles, a));
  }

  // ── GET ──────────────────────────────────────────────────────────────

  /** A new regime (501 / 205 Add New): {@code setDefaults} and the new-regime button state. */
  @Transactional(readOnly = true)
  public Std505Screen newScreen(Caller caller) {
    UserContext u = caller.user();
    Regime none = new Regime(null, "", false, List.of(), List.of(), "");
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, none);
    List<StandardsRegimeView.Client> clients = new ArrayList<>();
    // Licensees, and ministry users acting for a client, get their own client (SIL_GET_CLIENT_NAME; a blank
    // client found no name and was not added).
    if (u.hasClient()) {
      String name = dao.clientName(u.clientNumber());
      if (name != null) clients.add(new StandardsRegimeView.Client(u.clientNumber(), name, ""));
    }
    List<Long> orgs = u.orgUnitNo() == null ? List.of() : List.of(u.orgUnitNo());
    return new Std505Screen(null, "0", buttons(b, null, false), orgUnitOptions(b, u),
        new Std505Screen.Defaults("Y", clients, orgs));
  }

  /** An existing regime and a layer tab (handleGet, TabLayerX). */
  @Transactional(readOnly = true)
  public Std505Screen screen(long regimeId, String layerCode, Caller caller) {
    StandardsRegimeView view = reader.read(regimeId, layerCode, caller.canPerform().test(FSP_AMD_NUM_ACTION));
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, Regime.of(view));
    return new Std505Screen(view, Long.toString(dao.usedBySsu(regimeId)),
        buttons(b, view, dao.linkedToFsp(regimeId)), orgUnitOptions(b, caller.user()), null);
  }

  static Std505Screen.Buttons buttons(StandardsRegimeButtons b, StandardsRegimeView view, boolean linkedToFsp) {
    boolean layer = view != null && view.layer().standardsRegimeLayerId() != null;
    String selected = view == null ? "I" : view.layerSelected();
    return new Std505Screen.Buttons(b.enableSave(), b.selectionEnabled(), b.enableClient(),
        b.enableLayerSpecies(layer), b.enableDeleteLayer(layer),
        view != null && b.copyLayerEnabled(selected, anyLayerValue(view.layer())), b.enableCopy(layer),
        b.enableSubmit(layer), b.enableDelete(), b.defaultIndEditable(), linkedToFsp);
  }

  /** {@code getCopyLayerEnabled}'s nine values (not the unit). */
  static boolean anyLayerValue(StandardsRegimeView.Layer l) {
    return !(l.targetStocking().isBlank() && l.minHorizontalDistance().isBlank()
        && l.minPrefStockingStandard().isBlank() && l.minStockingStandard().isBlank()
        && l.residualBasalArea().isBlank() && l.minPostSpacing().isBlank() && l.maxPostSpacing().isBlank()
        && l.maxConifer().isBlank() && l.hghtRelativeToComp().isBlank());
  }

  /**
   * {@code getShownOrgUnitCodes}: with Save enabled, {@code results.lookup.orgUnitFiltered} for the user's org unit
   * (legacy passed the user's org unit list; the token carries one org unit), otherwise every org unit.
   */
  private List<CodeEntry> orgUnitOptions(StandardsRegimeButtons b, UserContext u) {
    if (!b.enableSave()) return codeLists.list("sil.lookup.orgunit");
    return codeLists.list("results.lookup.orgUnitFiltered", u.orgUnitNo() == null ? "" : u.orgUnitNo().toString());
  }

  // ── Save (section 1) ─────────────────────────────────────────────────

  /**
   * Save ({@code handleSave}, {@code RESULTS_505_STDS_PROPOSAL.SAVE}): {@code getEnableSave}, forceFormats, the Save
   * validators, then ADD (status DFT, org units and clients) or CHANGE (revision-checked header, org units and
   * clients replaced; an empty client list leaves the clients, as legacy). A non-DFT regime is audited with the
   * status as action code ("Standard was modified."). Disabled fields keep their stored value: the Ministry Default
   * Standard without approve authority, the Effective date of an FSP-linked regime.
   */
  @Transactional
  public Std505Requests.Result save(Long regimeId, Std505Requests.Header request, Caller caller) {
    if (request == null) throw new BusinessRuleException(RuleViolation.error(SAVE_REFUSED));
    StandardsRegimeReader.Facts facts = regimeId == null ? null : reader.facts(regimeId);
    Regime regime = facts == null ? new Regime(null, "", false, List.of(), List.of(), "") : facts.regime();
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, regime);
    if (!b.enableSave()) throw new BusinessRuleException(RuleViolation.error(SAVE_REFUSED));

    Std505Requests.Header h = Std505Rules.forceFormats(request);
    List<RuleViolation> v = new ArrayList<>(Std505Rules.save(h));
    RuleViolation dup = Std505Rules.clientDuplicate(h.clientNumbers());
    if (dup != null) v.add(dup);
    if (!v.isEmpty()) throw new BusinessRuleException(v);

    Header stored = facts == null ? null : facts.header();
    String defaultInd = b.defaultIndEditable() ? yn(h.mofDefaultStandardInd(), "N")
        : stored == null ? "N" : yn(stored.mofDefaultStandardInd(), "N");
    String effective = stored != null && dao.linkedToFsp(regimeId) ? stored.effectiveDate() : h.effectiveDate();
    Std505Dao.HeaderValues values = new Std505Dao.HeaderValues(nul(h.standardsRegimeName()),
        nul(h.standardsObjective()), nul(h.regulationCode()), nul(h.geographicDescription()), nul(trim(effective)),
        nul(trim(h.expiryDate())), nul(h.regenObligationInd()), num(h.regenDelayOffsetYrs()),
        num(h.freeGrowingEarlyOffsetYrs()), num(h.freeGrowingLateOffsetYrs()), num(h.noRegenEarlyOffsetYrs()),
        num(h.noRegenLateOffsetYrs()), nul(h.additionalStandards()), defaultInd);
    String userId = caller.user().userId();
    List<Long> orgs = dao.existingOrgUnits(new ArrayList<>(new LinkedHashSet<>(h.orgUnitNos())));
    List<String> clients = dao.existingClients(new ArrayList<>(new LinkedHashSet<>(h.clientNumbers())));

    long id;
    if (regimeId == null) {
      id = dao.insertRegime(values, userId);
      orgs.forEach(o -> dao.insertOrgUnit(id, o, userId));
      clients.forEach(c -> dao.insertClient(id, c, userId));
    } else {
      id = regimeId;
      if (h.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified(PKG, "CHANGE", TABLE));
      startEventUnlessDraft(id, stored.standardsRegimeStatusCode(), "Standard was modified.", userId);
      RevisionCheck.requireOneRow(dao.updateRegime(id, values, h.revisionCount(), userId),
          RevisionCheck.modified(PKG, "CHANGE", TABLE));
      if (!h.orgUnitNos().isEmpty()) {
        List<Long> current = dao.orgUnitNos(id);
        current.stream().filter(o -> !orgs.contains(o)).forEach(o -> dao.deleteOrgUnit(id, o));
        orgs.stream().filter(o -> !current.contains(o)).forEach(o -> dao.insertOrgUnit(id, o, userId));
      }
      if (!h.clientNumbers().isEmpty()) {
        List<String> current = dao.clientNumbers(id);
        current.stream().filter(c -> !clients.contains(c)).forEach(c -> dao.deleteClient(id, c));
        clients.stream().filter(c -> !current.contains(c)).forEach(c -> dao.insertClient(id, c, userId));
      }
    }
    return result(id, null, caller, SAVE_SUCCESS);
  }

  // ── Copy / Submit / Delete (section 6) ───────────────────────────────

  /**
   * Copy ({@code handleCopy}, {@code RESULTS_505_STDS_PROPOSAL.COPY}): {@code getEnableCopy}, then the copy with the
   * user's org unit and client. "Copy successful." and the copy is shown.
   */
  @Transactional
  public Std505Requests.CopyResult copy(long regimeId, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, facts.regime());
    if (!b.enableCopy(layerPresent(regimeId))) throw new BusinessRuleException(RuleViolation.error(COPY_REFUSED));
    return doCopy(regimeId, caller);
  }

  /** RESULTS205 Copy from RESULTS501 ({@code get205CopyEnabled}); legacy then forwarded to 505 with the copy. */
  @Transactional
  public Std505Requests.CopyResult copyFromReview(long regimeId, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(Std205Service.SCREEN, caller, facts.regime());
    if (!b.copy205Enabled()) throw new BusinessRuleException(RuleViolation.error(COPY_REFUSED));
    return doCopy(regimeId, caller);
  }

  private Std505Requests.CopyResult doCopy(long regimeId, Caller caller) {
    UserContext u = caller.user();
    long id = dao.copy(regimeId, u.orgUnitNo(), u.hasClient() ? u.clientNumber() : null, u.userId());
    Std505Requests.Result r = result(id, null, caller, COPY_SUCCESS);
    return new Std505Requests.CopyResult(id, r.messages(), r.screen());
  }

  /** Submit ({@code handleSubmit}): see {@link StandardsRegimeDecisions#submit(long, Long, Caller)}. */
  @Transactional
  public Std505Requests.Result submit(long regimeId, Std505Requests.Revision req, Caller caller) {
    Long rc = req == null ? null : req.revisionCount();
    if (rc == null) throw new BusinessRuleException(RevisionCheck.modified(PKG, "SUBMIT", TABLE));
    decisions.submit(regimeId, rc, caller);
    return result(regimeId, null, caller, StandardsRegimeDecisions.SUBMIT_SUCCESS);
  }

  /**
   * Delete ({@code handleDelete}, {@code REMOVE}): {@code getEnableDelete}, then the children and the regime
   * (revision-checked). Every attachment's object is deleted after the commit (legacy deleted only the one in the
   * edit buffer and orphaned the rest). The screen resets to a new regime.
   */
  @Transactional
  public Std505Requests.Result delete(long regimeId, Std505Requests.Revision req, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, facts.regime());
    if (!b.enableDelete()) throw new BusinessRuleException(RuleViolation.error(DELETE_REFUSED));
    Long rc = req == null ? null : req.revisionCount();
    if (rc == null) throw new BusinessRuleException(RevisionCheck.modified(PKG, "REMOVE", TABLE));
    if (dao.preApprovalOrFspRows(regimeId) > 0) {
      throw new BusinessRuleException(RuleViolation.error(DELETE_REFERENCED));
    }
    List<String> guids = regimes.attachments(regimeId).stream().map(StandardsRegimeDao.AttachmentRow::guid)
        .filter(g -> g != null && !g.isEmpty()).toList();
    String userId = caller.user().userId();
    RevisionCheck.requireOneRow(dao.removeRegime(regimeId, rc), RevisionCheck.modified(PKG, "REMOVE", TABLE));
    String status = facts.header().standardsRegimeStatusCode();
    if (!status.isEmpty() && !StandardsRegimeButtons.STATUS_DRAFT.equals(status)) {
      audit.startEvent(AuditEventRequest.forRegime(regimeId, "DEL", "Standard was deleted.", userId)
          .withRegime(regimeId, status));
    }
    guids.forEach(stored::deleteAfterCommit);
    return new Std505Requests.Result(texts(List.of(DELETE_SUCCESS)), newScreen(caller));
  }

  // ── BGC (section 3) ──────────────────────────────────────────────────

  /**
   * Save Bgc ({@code SAVE_BGC_ITEM}): {@code getEnableSave}, forceFormats (zone upper, subzone lower), the BEC set;
   * audited when not DFT; ADD refuses a duplicate combination, CHANGE does not check it (legacy); then the regime
   * revision ({@code UPDATE_AUDIT_INFO}).
   */
  @Transactional
  public Std505Requests.Result saveBgc(long regimeId, Long siteSeriesId, Std505Requests.Bgc req, Caller caller) {
    Header h = requireSave(regimeId, caller);
    BecFields bec = new BecFields(req.bgcZoneCode(), req.bgcSubzoneCode(), req.bgcVariant(), req.bgcPhase(),
        req.becSiteSeriesCd(), req.becSiteSeriesPhaseCd(), req.becSeral()).formatted();
    throwIfAny(Std505Rules.saveBgc(bec, x -> validateBgc.validate(x) != null));
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, h.standardsRegimeStatusCode(), DETAILS_MODIFIED, userId);
    if (siteSeriesId != null) {
      if (req.revisionCount() == null) {
        throw new BusinessRuleException(RevisionCheck.modified(PKG, "CHANGE_ITEM", Std505Dao.SITE_SERIES));
      }
      RevisionCheck.requireOneRow(dao.updateBgc(siteSeriesId, regimeId, bec, req.revisionCount(), userId),
          RevisionCheck.modified(PKG, "CHANGE_ITEM", Std505Dao.SITE_SERIES));
    } else {
      if (dao.bgcExists(regimeId, bec)) {
        throw new BusinessRuleException(RuleViolation.error("results.error.usr.bgc.combination"));
      }
      dao.insertBgc(regimeId, bec, userId);
    }
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    return result(regimeId, null, caller, SAVE_SUCCESS);
  }

  /** Delete Bgc ({@code REMOVE_BGC_ITEM}). */
  @Transactional
  public Std505Requests.Result deleteBgc(long regimeId, long siteSeriesId, Std505Requests.ChildRevision req,
      Caller caller) {
    Header h = requireSave(regimeId, caller);
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, h.standardsRegimeStatusCode(), DETAILS_MODIFIED, userId);
    RuleViolation modified = RevisionCheck.modified(PKG, "REMOVE_ITEM", Std505Dao.SITE_SERIES);
    if (req == null || req.revisionCount() == null) throw new BusinessRuleException(modified);
    RevisionCheck.requireOneRow(dao.deleteBgc(siteSeriesId, regimeId, req.revisionCount()), modified);
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    return result(regimeId, null, caller, DELETE_SUCCESS);
  }

  // ── Attachments (section 2) ──────────────────────────────────────────

  /**
   * Save Attachment ({@code handleSaveAttachment}, {@code SAVE_ATTACHMENT}): {@code getEnableSave}, the empty-file and
   * five-attachment validators and the description, the virus check, then the row and the object (object first,
   * removed on rollback; register T5). A new row is not followed by {@code UPDATE_AUDIT_INFO} (legacy); a change is.
   */
  @Transactional
  public Std505Requests.Result saveAttachment(long regimeId, Long attachId, Std505Requests.Attachment req,
      MultipartFile file, Caller caller) {
    Header h = requireSave(regimeId, caller);
    boolean isNew = attachId == null;
    long size = file == null ? 0 : file.getSize();
    String description = req == null ? null : req.attachmentDescription();
    List<StandardsRegimeDao.AttachmentRow> rows = regimes.attachments(regimeId);
    throwIfAny(Std505Rules.saveAttachment(isNew, size, rows.size(), description));
    ScannedUpload upload = size > 0 ? uploads.check(file, UploadPolicy.STANDARDS_ATTACHMENT) : null;
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, h.standardsRegimeStatusCode(), DETAILS_MODIFIED, userId);
    if (isNew) {
      String name = AttachmentNames.legacy401Name(upload.fileName());
      String guid = ObjectKeys.newLegacyGuid();
      stored.putForNewRow(guid, upload.content(), upload.contentType(), name);
      dao.insertAttachment(regimeId, name, description,
          dao.mimeTypeCode(AttachmentNames.extension(upload.fileName())), guid, userId);
    } else {
      RuleViolation modified = RevisionCheck.modified(PKG, "CHANGE_ATTACHMENT", "STANDARDS_REGIME_ATTACHMENT");
      StandardsRegimeDao.AttachmentRow row = rows.stream().filter(a -> a.attachId() == attachId).findFirst()
          .orElseThrow(() -> new BusinessRuleException(modified));
      if (req.revisionCount() == null) throw new BusinessRuleException(modified);
      String name = null;
      String mime = null;
      String guid = row.guid();
      if (upload != null) {
        name = AttachmentNames.legacy401Name(upload.fileName());
        mime = dao.mimeTypeCode(AttachmentNames.extension(upload.fileName()));
        guid = ObjectKeys.newLegacyGuid();
        stored.putForNewRow(guid, upload.content(), upload.contentType(), name);
      }
      RevisionCheck.requireOneRow(dao.updateAttachment(attachId, regimeId, name, description, mime, guid,
          req.revisionCount(), userId), modified);
      if (upload != null && row.guid() != null && !row.guid().isEmpty()) stored.deleteAfterCommit(row.guid());
      bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    }
    return result(regimeId, null, caller, SAVE_SUCCESS);
  }

  /** Delete Attachment ({@code REMOVE_ATTACHMENT}); the object goes after the commit. */
  @Transactional
  public Std505Requests.Result deleteAttachment(long regimeId, long attachId, Std505Requests.ChildRevision req,
      Caller caller) {
    Header h = requireSave(regimeId, caller);
    RuleViolation modified = RevisionCheck.modified(PKG, "REMOVE_ATTACHMENT", "STANDARDS_REGIME_ATTACHMENT");
    StandardsRegimeDao.AttachmentRow row = regimes.attachments(regimeId).stream()
        .filter(a -> a.attachId() == attachId).findFirst().orElseThrow(() -> new BusinessRuleException(modified));
    if (req == null || req.revisionCount() == null) throw new BusinessRuleException(modified);
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, h.standardsRegimeStatusCode(), DETAILS_MODIFIED, userId);
    RevisionCheck.requireOneRow(dao.deleteAttachment(attachId, regimeId, req.revisionCount()), modified);
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    if (row.guid() != null && !row.guid().isEmpty()) stored.deleteAfterCommit(row.guid());
    return result(regimeId, null, caller, DELETE_SUCCESS);
  }

  // ── Layers (section 4) ───────────────────────────────────────────────

  /**
   * Save Layer ({@code RESULTS_505_SUB_LAYERS.MAINLINE('SAVE')}): {@code getEnableSave}, the layer validators,
   * audited when not DFT, ADD or CHANGE (revision-checked), then {@code UPDATE_AUDIT_INFO}. The tab must be one the
   * screen offers (Single without layers 1-4, else 1-4).
   */
  @Transactional
  public Std505Requests.Result saveLayer(long regimeId, String code, Std505Requests.Layer req, Caller caller) {
    Header h = requireSave(regimeId, caller);
    Layers layers = regimes.layers(regimeId);
    requireTab(layers, code);
    throwIfAny(Std505Rules.saveLayer(req));
    Long layerId = layers.idFor(code);
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, h.standardsRegimeStatusCode(), DETAILS_MODIFIED, userId);
    Std505Dao.LayerValues values = new Std505Dao.LayerValues(num(req.targetStocking()),
        num(req.minHorizontalDistance()), num(req.minPrefStockingStandard()), num(req.minStockingStandard()),
        num(req.residualBasalArea()), num(req.minPostSpacing()), num(req.maxPostSpacing()), num(req.maxConifer()),
        num(req.hghtRelativeToComp()), nul(req.treeSizeUnitCode()));
    RuleViolation modified = RevisionCheck.modified(LAYERS_PKG, "CHANGE", Std505Dao.LAYER);
    if (req.revisionCount() != null) {
      if (layerId == null) throw new BusinessRuleException(modified);
      RevisionCheck.requireOneRow(dao.updateLayer(layerId, regimeId, code, values, req.revisionCount(), userId),
          modified);
    } else {
      // Legacy added a second layer with the same code from a stale screen; refused here.
      if (layerId != null) throw new BusinessRuleException(modified);
      dao.insertLayer(regimeId, code, values, userId);
    }
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    return result(regimeId, code, caller, SAVE_SUCCESS);
  }

  /** Delete Layer ({@code REMOVE}): {@code getEnableDeleteLayer}, no species left (T41 / T42), revision-checked. */
  @Transactional
  public Std505Requests.Result deleteLayer(long regimeId, String code, Std505Requests.ChildRevision req,
      Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    Layers layers = regimes.layers(regimeId);
    Long layerId = layers.idFor(code);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, facts.regime());
    if (!b.enableDeleteLayer(layerId != null)) throw new BusinessRuleException(RuleViolation.error(LAYER_REFUSED));
    throwIfAny(Std505Rules.deleteLayer(dao.speciesCount(layerId, "Y"), dao.speciesCount(layerId, "N")));
    RuleViolation modified = RevisionCheck.modified(LAYERS_PKG, "REMOVE", Std505Dao.LAYER);
    if (req == null || req.revisionCount() == null) throw new BusinessRuleException(modified);
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, facts.header().standardsRegimeStatusCode(), DETAILS_MODIFIED, userId);
    RevisionCheck.requireOneRow(dao.deleteLayer(layerId, regimeId, req.revisionCount()), modified);
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    return result(regimeId, null, caller, DELETE_SUCCESS);
  }

  /**
   * Convert To Multi / Convert To Single ({@code CONVERT_LAYERS}): even only becomes layer 4 plus empty 1-3, uneven
   * only keeps the highest as Single and drops the others with their species, none gets empty 1-4; a mix is
   * {@code indeterminateLayer}. No audit event (the package turned auditing off). Then {@code UPDATE_AUDIT_INFO}.
   */
  @Transactional
  public Std505Requests.Result convertLayers(long regimeId, Std505Requests.Revision req, Caller caller) {
    requireSave(regimeId, caller);
    List<Std505Dao.LayerRef> refs = dao.layerRefs(regimeId);
    List<Std505Dao.LayerRef> even = refs.stream().filter(r -> "I".equals(r.code())).toList();
    List<Std505Dao.LayerRef> uneven = refs.stream().filter(r -> MULTI_CODES.contains(r.code()))
        .sorted((a, c) -> c.code().compareTo(a.code())).toList();
    String userId = caller.user().userId();
    String selected;
    if (!even.isEmpty() && !uneven.isEmpty()) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.indeterminateLayer"));
    } else if (!even.isEmpty()) {
      even.forEach(r -> dao.recodeLayer(r.layerId(), "4", userId));
      for (String c : List.of("1", "2", "3")) dao.insertEmptyLayer(regimeId, c, userId);
      selected = "4";
    } else if (!uneven.isEmpty()) {
      dao.recodeLayer(uneven.get(0).layerId(), "I", userId);
      uneven.stream().skip(1).forEach(r -> dao.deleteLayerAndSpecies(r.layerId()));
      selected = "I";
    } else {
      for (String c : List.of("1", "2", "3", "4")) dao.insertEmptyLayer(regimeId, c, userId);
      selected = "4";
    }
    bumpRegime(regimeId, req == null ? null : req.revisionCount(), userId);
    return result(regimeId, selected, caller, SAVE_SUCCESS);
  }

  /**
   * Copy Layers ({@code RESULTS_COPY_STND_LAYER} COPY, {@code copy_layers_505}): {@code getCopyLayerEnabled}, T39 /
   * T40, audited ("Standard was modified.") when the regime is APP (or AMD), then each checked layer (1-4, not the
   * shown one) receives the shown layer when it is missing or empty; a layer holding data aborts the copy
   * ({@code layerRecordExists}, rolled back). The regime revision is not bumped (legacy).
   */
  @Transactional
  public Std505Requests.Result copyLayers(long regimeId, String code, Std505Requests.CopyLayers req,
      Caller caller) {
    StandardsRegimeView view = reader.read(regimeId, code, false);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, Regime.of(view));
    Long focus = view.layer().standardsRegimeLayerId();
    if (!view.layerSelected().equals(code) || focus == null
        || !b.copyLayerEnabled(code, anyLayerValue(view.layer()))) {
      throw new BusinessRuleException(RuleViolation.error(LAYER_REFUSED));
    }
    List<String> targets = req == null ? List.of() : req.copyToLayers().stream().distinct().toList();
    throwIfAny(Std505Rules.copyLayers(targets, dao.speciesWithoutHeight(focus)));
    if (targets.stream().anyMatch(t -> !MULTI_CODES.contains(t) || t.equals(code))) {
      throw new BusinessRuleException(RuleViolation.error(LAYER_NOT_AVAILABLE, String.join(", ", targets)));
    }
    String status = view.header().standardsRegimeStatusCode();
    String userId = caller.user().userId();
    if (StandardsRegimeButtons.STATUS_APPROVED.equals(status) || "AMD".equals(status)) {
      audit.startEvent(AuditEventRequest.forRegime(regimeId, status, "Standard was modified.", userId)
          .withRegime(regimeId, status));
    }
    for (String t : targets) {
      if (!dao.copyLayerTo(regimeId, focus, t, userId)) {
        throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.layerRecordExists", t));
      }
    }
    return result(regimeId, code, caller, SAVE_SUCCESS);
  }

  // ── Species (section 5) ──────────────────────────────────────────────

  /**
   * Save Preferred / Save Acceptable ({@code RESULTS_505_SUB_SPECIES.MAINLINE('SAVE')}): {@code getEnableLayerSpecies},
   * T43-T48, audited when not DFT; ADD refuses a species already in either list ({@code species.exists}), CHANGE a
   * new code already on the layer; then {@code UPDATE_AUDIT_INFO}.
   */
  @Transactional
  public Std505Requests.Result saveSpecies(long regimeId, String code, boolean preferred, Std505Requests.Species req,
      Caller caller) {
    Ctx c = layerSpecies(regimeId, code, caller);
    throwIfAny(Std505Rules.saveSpecies(preferred, code, req.silvTreeSpeciesCodeNew(), req.minHeight()));
    String ind = preferred ? "Y" : "N";
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, c.status(), DETAILS_MODIFIED, userId);
    String newCode = req.silvTreeSpeciesCodeNew();
    BigDecimal height = num(req.minHeight());
    if (req.revisionCount() == null) {
      Map<String, Object> existing = dao.speciesRow(c.layerId(), newCode);
      if (existing != null) {
        boolean sameList = ind.equals(existing.get("PREFERRED_IND"));
        String list = sameList == preferred ? "Preferred" : "Acceptable";
        throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.species.exists", list));
      }
      dao.insertSpecies(c.layerId(), newCode, height, dao.nextSpeciesOrder(c.layerId(), ind), ind, userId);
    } else {
      String oldCode = Std505Rules.blank(req.silvTreeSpeciesCodeOld()) ? newCode : req.silvTreeSpeciesCodeOld();
      if (!newCode.equals(oldCode) && dao.speciesRow(c.layerId(), newCode) != null) {
        throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.species.exists",
            preferred ? "Preferred" : "Acceptable"));
      }
      RevisionCheck.requireOneRow(dao.updateSpecies(c.layerId(), oldCode, newCode, height, ind, req.revisionCount(),
          userId), RevisionCheck.modified(SPECIES_PKG, "CHANGE", Std505Dao.SPECIES));
    }
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    return result(regimeId, code, caller, SAVE_SUCCESS);
  }

  /** Delete Preferred / Delete Acceptable ({@code REMOVE}); the list's later rows move up one. */
  @Transactional
  public Std505Requests.Result deleteSpecies(long regimeId, String code, boolean preferred, String speciesCode,
      Std505Requests.ChildRevision req, Caller caller) {
    Ctx c = layerSpecies(regimeId, code, caller);
    String ind = preferred ? "Y" : "N";
    RuleViolation modified = RevisionCheck.modified(SPECIES_PKG, "REMOVE", Std505Dao.SPECIES);
    if (req == null || req.revisionCount() == null) throw new BusinessRuleException(modified);
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, c.status(), DETAILS_MODIFIED, userId);
    Map<String, Object> row = dao.speciesRow(c.layerId(), speciesCode);
    RevisionCheck.requireOneRow(dao.deleteSpecies(c.layerId(), speciesCode, ind, req.revisionCount()), modified);
    Object order = row == null ? null : row.get("SPECIES_ORDER");
    if (order instanceof Number n) dao.closeSpeciesGap(c.layerId(), ind, n.intValue(), userId);
    bumpRegime(regimeId, req.standardsRevisionCount(), userId);
    return result(regimeId, code, caller, DELETE_SUCCESS);
  }

  private record Ctx(long layerId, String status) {
  }

  private Ctx layerSpecies(long regimeId, String code, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    Long layerId = regimes.layers(regimeId).idFor(code);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, facts.regime());
    if (!b.enableLayerSpecies(layerId != null)) throw new BusinessRuleException(RuleViolation.error(LAYER_REFUSED));
    return new Ctx(layerId, facts.header().standardsRegimeStatusCode());
  }

  // ── RESULTS205 entered from RESULTS501 ──────────────────────────────

  /**
   * RESULTS205 Save from RESULTS501 ({@code handleSave} on the 205 form): {@code get205SaveEnabled}, the 505 Save
   * validators on the stored regime with the edited dates, then SAVE / CHANGE (only the dates differ; org units
   * and clients unchanged), audited with the status as action code when not DFT.
   */
  @Transactional
  public void saveDates(long regimeId, Std505Requests.Dates req, Caller caller) {
    StandardsRegimeView view = reader.read(regimeId, null, false);
    StandardsRegimeButtons b = new StandardsRegimeButtons(Std205Service.SCREEN, caller, Regime.of(view));
    if (!b.save205Enabled()) throw new BusinessRuleException(RuleViolation.error(SAVE_REFUSED));
    Header s = view.header();
    String eff = req == null ? "" : trim(req.effectiveDate());
    String exp = req == null ? "" : trim(req.expiryDate());
    Std505Requests.Header h = new Std505Requests.Header(s.standardsRegimeName(), s.mofDefaultStandardInd(),
        s.standardsObjective(), s.regulationCode(), s.geographicDescription(), eff, exp, s.regenObligationInd(),
        s.regenDelayOffsetYrs(), s.freeGrowingEarlyOffsetYrs(), s.freeGrowingLateOffsetYrs(),
        s.noRegenEarlyOffsetYrs(), s.noRegenLateOffsetYrs(), s.additionalStandards(),
        view.orgUnits().stream().map(StandardsRegimeView.OrgUnit::orgUnitNo).toList(),
        view.clients().stream().map(StandardsRegimeView.Client::clientNumber).toList(),
        req == null ? null : req.revisionCount());
    throwIfAny(Std505Rules.save(Std505Rules.forceFormats(h)));
    if (h.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified(PKG, "CHANGE", TABLE));
    String userId = caller.user().userId();
    startEventUnlessDraft(regimeId, s.standardsRegimeStatusCode(), "Standard was modified.", userId);
    RevisionCheck.requireOneRow(dao.updateDates(regimeId, nul(eff), nul(exp), h.revisionCount(), userId),
        RevisionCheck.modified(PKG, "CHANGE", TABLE));
  }

  // ── shared ───────────────────────────────────────────────────────────

  private boolean layerPresent(long regimeId) {
    Layers l = regimes.layers(regimeId);
    return l.singleId() != null || l.multi();
  }

  /** The tab must exist on the screen: Single when no layer 1-4 exists, else 1-4. */
  static void requireTab(Layers layers, String code) {
    boolean ok = layers.multi() ? MULTI_CODES.contains(code) : "I".equals(code);
    if (!ok) throw new BusinessRuleException(RuleViolation.error(LAYER_NOT_AVAILABLE, String.valueOf(code)));
  }

  private Header requireSave(long regimeId, Caller caller) {
    StandardsRegimeReader.Facts facts = reader.facts(regimeId);
    StandardsRegimeButtons b = new StandardsRegimeButtons(SCREEN, caller, facts.regime());
    if (!b.enableSave()) throw new BusinessRuleException(RuleViolation.error(SAVE_REFUSED));
    return facts.header();
  }

  /** Legacy: {@code IF status != 'DFT' THEN INSERT_AUDIT_EVENT(id, status, status, description)}. */
  private void startEventUnlessDraft(long regimeId, String status, String description, String userId) {
    if (status == null || status.isEmpty() || StandardsRegimeButtons.STATUS_DRAFT.equals(status)) return;
    audit.startEvent(AuditEventRequest.forRegime(regimeId, status, description, userId).withRegime(regimeId, status));
  }

  /** {@code UPDATE_AUDIT_INFO(regime, user, P_STANDARDS_REVISION_COUNT)}: the parent lock of a child edit. */
  private void bumpRegime(long regimeId, Long standardsRevisionCount, String userId) {
    RuleViolation modified = RevisionCheck.modified(PKG, "UPDATE_AUDIT_INFO", TABLE);
    if (standardsRevisionCount == null) throw new BusinessRuleException(modified);
    RevisionCheck.requireOneRow(dao.updateAuditInfo(regimeId, standardsRevisionCount, userId), modified);
  }

  private Std505Requests.Result result(long regimeId, String layer, Caller caller, String key) {
    return new Std505Requests.Result(texts(List.of(key)), screen(regimeId, layer, caller));
  }

  private static void throwIfAny(List<RuleViolation> v) {
    if (!v.isEmpty()) throw new BusinessRuleException(v);
  }

  List<String> texts(List<String> keys) {
    return keys.stream().map(k -> messages.getMessage(k, null, k, Locale.CANADA)).toList();
  }

  static BigDecimal num(String v) {
    if (v == null || v.trim().isEmpty()) return null;
    try {
      return new BigDecimal(v.trim());
    } catch (NumberFormatException e) {
      return BigDecimal.valueOf(Double.parseDouble(v.trim()));
    }
  }

  static String nul(String v) {
    return v == null || v.isEmpty() ? null : v;
  }

  private static String trim(String v) {
    return v == null ? "" : v.trim();
  }

  private static String yn(String v, String dflt) {
    return "Y".equals(v) || "N".equals(v) ? v : dflt;
  }
}
