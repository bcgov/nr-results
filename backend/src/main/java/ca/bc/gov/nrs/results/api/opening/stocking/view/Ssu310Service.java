package ca.bc.gov.nrs.results.api.opening.stocking.view;

import static ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Formats.jdbcText;
import static ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Formats.nz;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailOpenings;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS310 Stocking Standards ({@code Results310StockingStdsAction}): the read-only SU pager
 * with its layer grid, the server steps of the 310 buttons (the 311 mode check, Amendment,
 * Submit Amendment). Spec: docs/legacy/screens.md "S310", docs/legacy/business-rules-java.md §4.3,
 * plsql-catalog RESULTS_310_STOCKING_STDS / RESULTS_310_SUB_LAYER and "Amendment lifecycle".
 */
@Service
public class Ssu310Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS310STOCKINGSTDSACTION";

  /** The DB action {@code FSPLinks} needed for the amendment number of each FSP link. */
  static final String FSP_AMD_NUM_ACTION = "RESULTS_FSP_AMD_NUM";

  /** "Corrections and Minor Amendments cannot be applied to openings that are currently being amended." */
  static final String IN_AMD_STATUS = "results.web.usr.database.record.openingInAmdStatus";

  /** "Save successful." */
  static final String SAVE_SUCCESS = "results.web.warning.save.success";

  /** Statuses in which the Amendment button is enabled ({@code getAmendmentApprovalRequiredEnabled}). */
  static final Set<String> AMENDMENT_STATUSES = Set.of("APP", "AMD", "SUB");

  private final Ssu310Dao dao;
  private final ApprovedSuReader approved;
  private final TombstoneService tombstones;
  private final OpeningWriteSupport writes;
  private final AuditService audit;
  private final WebadeActions webade;
  private final MessageSource messages;
  private final Clock clock;
  /** Legacy submit e-mails (null in unit tests that don't cover them). */
  private final MailNotifier mail;

  @Autowired
  public Ssu310Service(Ssu310Dao dao, ApprovedSuReader approved, TombstoneService tombstones,
      OpeningWriteSupport writes, AuditService audit, WebadeActions webade, MessageSource messages,
      MailNotifier mail) {
    this(dao, approved, tombstones, writes, audit, webade, messages, Clock.systemDefaultZone(), mail);
  }

  Ssu310Service(Ssu310Dao dao, ApprovedSuReader approved, TombstoneService tombstones, OpeningWriteSupport writes,
      AuditService audit, WebadeActions webade, MessageSource messages, Clock clock) {
    this(dao, approved, tombstones, writes, audit, webade, messages, clock, null);
  }

  Ssu310Service(Ssu310Dao dao, ApprovedSuReader approved, TombstoneService tombstones, OpeningWriteSupport writes,
      AuditService audit, WebadeActions webade, MessageSource messages, Clock clock, MailNotifier mail) {
    this.mail = mail;
    this.dao = dao;
    this.approved = approved;
    this.tombstones = tombstones;
    this.writes = writes;
    this.audit = audit;
    this.webade = webade;
    this.messages = messages;
    this.clock = clock;
  }

  // ---------------------------------------------------------------------------------------------
  // GET
  // ---------------------------------------------------------------------------------------------

  /**
   * {@code handleGet}: {@code MAINLINE('GET')} (tombstone view rules first, then {@code get}) and
   * the RESULTS325 milestones for {@code milestoneDatesAcceptable()}. The layer grid is a
   * separate call ({@link #layers}) for the SU on show.
   */
  @Transactional(readOnly = true)
  public Ssu310Screen get(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Ssu310Dao.OpeningRow op = dao.opening(openingId).orElse(null);
    if (op == null) return new Ssu310Screen("", "", null, "N", List.of());
    LocalDateTime now = LocalDateTime.now(clock);

    boolean spatial = Ssu310Formats.spatialRequired(now, dao.spatialRequiredDate(op.openCategoryCode()),
        op.approveDate(), dao.spSpatialDate(openingId));

    Set<String> overdueSus = new HashSet<>();
    for (String[] fg : dao.fgDueLate(openingId)) {
      if (Ssu310Formats.dueLatePassed(now, fg[1])) overdueSus.add(nz(fg[0]));
    }

    String amendmentNumber = Ssu310Formats.amendmentNumber(op.openingStatusCode(), op.maxAmendmentNumber());
    boolean canAmdNum = webade.can(FSP_AMD_NUM_ACTION);
    Map<Long, List<Ssu310FspLink>> fspCache = new HashMap<>();

    List<Ssu310Unit> units = new ArrayList<>();
    for (Ssu310Dao.UnitRow r : dao.units(openingId)) {
      List<Ssu310FspLink> links = r.standardsRegimeId() == null ? List.of()
          : fspCache.computeIfAbsent(r.standardsRegimeId(), id -> fspLinks(id, canAmdNum));
      units.add(new Ssu310Unit(r.ssuId(), nz(r.standardsUnitId()), jdbcText(r.netArea()), nz(r.expiryDate()),
          jdbcText(r.maxSoilDist()), nz(r.bgcZoneCode()), nz(r.bgcSubzoneCode()), nz(r.bgcVariant()),
          nz(r.bgcPhase()), nz(r.becSiteSeries()), nz(r.becSiteType()), nz(r.becSeral()),
          nz(r.regenObligationInd()), amendmentNumber, r.standardsRegimeId() == null ? ""
              : Long.toString(r.standardsRegimeId()),
          nz(r.standardsRegimeName()), nz(r.additionalStandards()),
          r.additionalStandards() == null ? "No" : "Yes",
          jdbcText(r.nrEarly()), jdbcText(r.nrLate()), jdbcText(r.rgDelay()), jdbcText(r.fgEarly()),
          jdbcText(r.fgLate()), text(r.revisionCountSsu()), text(r.stockingEcologyId()), text(r.revisionCountSe()),
          String.join(",", links.stream().map(Ssu310FspLink::fspId).toList()), links,
          r.attachmentCount() == 0 ? "N" : "Y", r.declaredCount() > 0 ? "Y" : "N", nz(r.regenDate()),
          r.commentCount() > 0 ? "Y" : "N", nz(r.silvCommentTypeCd()),
          overdueSus.contains(nz(r.standardsUnitId()))));
    }
    return new Ssu310Screen(nz(op.openingStatusCode()), nz(op.approveText()), op.revisionCount(),
        spatial ? "Y" : "N", units);
  }

  /**
   * {@code FSPLinks.getFsp_Ids_As_Links}: one link per id of {@code RESULTS_GET_FSP_ID_LIST}, each
   * with {@code RESULTS_FSP_AMD_NUM}. A NULL MAX read with {@code getInt} is "0"; a user without
   * the DB action got the default "0" (the SQLException was caught).
   */
  List<Ssu310FspLink> fspLinks(long regimeId, boolean canAmendmentNumber) {
    List<Ssu310FspLink> out = new ArrayList<>();
    for (Long fspId : dao.fspIds(regimeId)) {
      Long amd = canAmendmentNumber ? dao.fspAmendmentNumber(fspId) : null;
      out.add(new Ssu310FspLink(Long.toString(fspId), amd == null ? "0" : Long.toString(amd)));
    }
    return out;
  }

  /**
   * {@code RESULTS_310_SUB_LAYER.MAINLINE(ssu)}: the SU's layers, one row per layer, ordered by
   * the layer text descending (I, 4, 3, 2, 1), with the preferred and acceptable species columns.
   */
  @Transactional(readOnly = true)
  public List<Ssu310Layer> layers(long openingId, long stockingStandardUnitId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Map<Long, List<Ssu310Dao.LayerSpeciesRow>> species = dao.layerSpecies(stockingStandardUnitId);
    List<Ssu310Layer> out = new ArrayList<>();
    for (Ssu310Dao.LayerRow l : dao.layers(openingId, stockingStandardUnitId)) {
      List<Ssu310Formats.SpeciesEntry> pref = new ArrayList<>();
      List<Ssu310Formats.SpeciesEntry> acc = new ArrayList<>();
      for (Ssu310Dao.LayerSpeciesRow s : species.getOrDefault(l.layerId(), List.of())) {
        // DECODE(preferred_ind, 'Y', ...) / DECODE(preferred_ind, 'N', ...): other values show in neither.
        if ("Y".equals(s.preferredInd())) pref.add(new Ssu310Formats.SpeciesEntry(s.code(), s.minHeight()));
        else if ("N".equals(s.preferredInd())) acc.add(new Ssu310Formats.SpeciesEntry(s.code(), s.minHeight()));
      }
      out.add(new Ssu310Layer(nz(l.layer()), Ssu310Formats.speciesList(pref, true),
          Ssu310Formats.speciesList(acc, false), jdbcText(l.targetStocking()), jdbcText(l.minStockingStandard()),
          jdbcText(l.minPrefStockingStandard()), jdbcText(l.minHorizontalDistance()),
          jdbcText(l.residualBasalArea()), jdbcText(l.minPostSpacing()), jdbcText(l.maxPostSpacing()),
          jdbcText(l.maxConifer()), Ssu310Formats.htToComp(l.hghtRelativeToComp(), l.treeSizeUnitCode())));
    }
    // ORDER BY 1 DESC on the layer text (VARCHAR2 binary compare).
    out.sort((a, b) -> b.layer().compareTo(a.layer()));
    return out;
  }

  // ---------------------------------------------------------------------------------------------
  // Buttons
  // ---------------------------------------------------------------------------------------------

  /**
   * {@code handleMinorAmendment} (Approved Variation, Site Plan Amendment, Correction, Minor
   * Amendment): {@code RESULTS_GET_OPEN_STATUS(opening)}; anything but {@code APP} gives
   * "Corrections and Minor Amendments cannot be applied to openings that are currently being
   * amended." and the screen reloads. Otherwise the user goes on to RESULTS311 in that mode.
   */
  @Transactional(readOnly = true)
  public void checkChangeMode(long openingId, Ssu310ChangeMode mode, UserContext user) {
    tombstones.requireViewable(openingId, user);
    String status = dao.opening(openingId).map(Ssu310Dao.OpeningRow::openingStatusCode).orElse(null);
    if (!"APP".equals(status)) throw new BusinessRuleException(RuleViolation.error(IN_AMD_STATUS));
  }

  /**
   * Amendment ("Major Amendment", and the "Amendment Request" link): {@code MAINLINE('AMENDMENT')}
   * creates the amendment only when the opening is {@code APP}
   * ({@code RESULTS_310_STOCKING_STDS.create_amendment} → {@code RESULTS_OPENING.CREATE_AMENDMENT});
   * for an AMD / SUB opening the AMD rows exist already and legacy just re-read before going to
   * RESULTS312. On a creation: "Save successful.".
   *
   * <p>Server-side status lock (register S9): the button is enabled only for APP / AMD / SUB;
   * any other status is {@code opening.status.changed}.
   */
  @Transactional
  public Ssu310ActionResult createAmendment(long openingId, Ssu310ActionRequest req, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req == null ? null : req.keyCheck(), user);
    if (!AMENDMENT_STATUSES.contains(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
    if (!"APP".equals(op.openingStatusCode())) return new Ssu310ActionResult(false, List.of());

    createAmendment(openingId, user.userId());
    return new Ssu310ActionResult(true, List.of(UiMessage.info(text(SAVE_SUCCESS))));
  }

  /**
   * {@code RESULTS_OPENING.CREATE_AMENDMENT(opening, user)} (online variant, {@code p_esf_submission
   * FALSE}), in legacy order: the next amendment number; audit event AMD "Opening Amended."
   * (status 'APP'); the OPENING_AMENDMENT_HISTORY row; each SSU into STOCKING_STANDARD_UNIT_AMD with
   * the derived obligations and {@code amendment_rationale_comment NULL}; STOCKING_ECOLOGY,
   * STOCKING_LAYER and STOCKING_LAYER_SPECIES copied 1:1 (same ids, audit columns and revision
   * counts); geometry is not copied; then OPENING to 'AMD' (+1, no revision check).
   *
   * <p>Audit details: the event status is 'APP', so the {@code *_AMD} triggers' gate
   * ({@code status = 'AMD'}) is closed and they log nothing; the OPENING trigger logs the
   * status change APP → AMD.
   *
   * @return the new amendment number
   */
  int createAmendment(long openingId, String userId) {
    return createAmendment(openingId, userId, false);
  }

  /**
   * {@code RESULTS_OPENING.CREATE_AMENDMENT(opening, user, OUT n, p_esf_submission)}: with {@code esfSubmission} the
   * XML submission variant (docs/legacy/esf-submissions.md §9 C.4), which also starts the audit event SUB "Opening is
   * submitted(esf) for review." (same amendment number) right after AMD; the rest is the online variant above.
   */
  public int createAmendment(long openingId, String userId, boolean esfSubmission) {
    int amd = dao.nextAmendmentNumber(openingId);
    audit.startEvent(AuditEventRequest.forOpening(openingId, "AMD", "Opening Amended.", userId)
        .withOpeningStatus("APP").withAmendmentNumber(amd));
    if (esfSubmission) {
      audit.startEvent(AuditEventRequest.forOpening(openingId, "SUB", "Opening is submitted(esf) for review.", userId)
          .withAmendmentNumber(amd));
    }
    dao.insertAmendmentHistory(openingId, amd, userId);
    Map<Long, ApprovedSu.Obligations> obligations = approved.obligations(openingId);
    for (Long ssuId : dao.ssuIds(openingId)) {
      dao.insertSsuAmd(ssuId, obligations.getOrDefault(ssuId, ApprovedSuReader.derive(List.of())));
    }
    dao.copyEcologyLayersSpeciesToAmd(openingId);
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    dao.openingToAmd(openingId, userId);
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
    return amd;
  }

  /**
   * Submit Amendment: {@code RESULTS_201_INBOX_SRCH.MAINLINE('SUBMIT')} with the opening status
   * the screen loaded. Audit event SUB "Opening is submitted for review." (current amendment
   * number), then {@code SUBMIT_AMENDMENT}: OPENING_AMENDMENT_HISTORY submitted by / date (+1, no
   * revision check), then OPENING to 'SUB' with the loaded revision count. Either update matching
   * no row is {@code record.modified:RESULTS_201_INBOX_SRCH,SUBMIT_AMENDMENT,<table>} and the
   * whole submit rolls back. Then "Save successful.".
   *
   * <p>Server-side status lock (S9): the button is enabled only for AMD; legacy's CHANGE did
   * nothing for SUB and would have <em>approved</em> a DFT opening, so anything but AMD is
   * {@code opening.status.changed}.
   *
   * <p>After the commit legacy sent {@code districtAmendSubmitEmail} to the opening's district and
   * {@code licenseeAmendSubmitEmail} to the submitting user (outcome on the SUB audit event); their
   * missing-address warnings come before "Save successful." ({@link #sendSubmitEmails}).
   */
  @Transactional
  public Ssu310ActionResult submitAmendment(long openingId, Ssu310ActionRequest req, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req == null ? null : req.keyCheck(), user);
    if (!"AMD".equals(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
    Integer amd = dao.currentAmendmentNumber(openingId);
    AuditContext event = audit.startEvent(AuditEventRequest.forOpening(openingId, "SUB",
        "Opening is submitted for review.", user.userId()).withAmendmentNumber(amd));
    long revision = req == null || req.openingRevisionCount() == null ? -1 : req.openingRevisionCount();
    submitAmendmentRows(openingId, amd, revision, user);
    List<UiMessage> out = new ArrayList<>(sendSubmitEmails(openingId, event == null ? null : event.eventId(), user));
    out.add(UiMessage.info(text(SAVE_SUCCESS)));
    return new Ssu310ActionResult(true, List.copyOf(out));
  }

  /**
   * The bare {@code RESULTS_201_INBOX_SRCH.SUBMIT_AMENDMENT}: the amendment's OPENING_AMENDMENT_HISTORY row gets
   * submitted by / date, and the opening goes to SUB at {@code openingRevisionCount}, audited under whatever event
   * the caller started. No status check, event or e-mail: RESULTS310 ({@link #submitAmendment}) and RESULTS108
   * (through {@code inbox.ReliefAmendmentAdapter}) each do their own, as legacy's callers did.
   */
  @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
  public void submitAmendmentRows(long openingId, Integer amd, long openingRevisionCount, UserContext user) {
    if (dao.submitAmendmentHistory(openingId, amd, user.userId()) <= 0) {
      throw new BusinessRuleException(
          RevisionCheck.modified("RESULTS_201_INBOX_SRCH", "SUBMIT_AMENDMENT", "OPENING_AMENDMENT_HISTORY"));
    }
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    if (dao.submitOpening(openingId, openingRevisionCount, user.userId()) <= 0) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_201_INBOX_SRCH", "SUBMIT_AMENDMENT", "OPENING"));
    }
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
  }

  /** Current amendment number ({@code RESULTS_GET_AMENDMENT_NUMBER}). */
  public Integer currentAmendmentNumber(long openingId) {
    return dao.currentAmendmentNumber(openingId);
  }

  /**
   * Legacy {@code sendSubmitNotification} (Results310StockingStdsAction.java:543-595): the district
   * e-mail to the tombstone org unit ({@code OPENING.ADMIN_DISTRICT_NO}), then the user e-mail with the
   * SUB event id (legacy {@code P_AUDIT_EVENT_ID} = MAX event id of the opening = this event). Status is
   * the literal "SUB". The nightly RESULTS_601 batch also mails the district about SUB events whose
   * EMAIL_SENT_IND is not 'Y' (docs/notifications.md).
   */
  private List<UiMessage> sendSubmitEmails(long openingId, Long auditEventId, UserContext user) {
    if (mail == null) return List.of();
    MailOpenings.OpeningMailFacts op = mail.openingFacts(openingId);
    Map<String, String> values = new java.util.LinkedHashMap<>();
    values.put("OPENING_ID", Long.toString(openingId));
    values.put("OPENING_STATUS", "SUB");
    values.put("SUBMITTER", user.userId());
    values.put("SUBMISSION_DATE", mail.today());
    values.put("LICENSE", op.forestFileId());
    values.put("CUTTING-PERMIT", op.cuttingPermitId());
    values.put("BLOCK", op.cutBlockId());
    values.put("LINK", mail.openingHistoryLink(openingId));
    List<UiMessage> out = new ArrayList<>(mail.toDistrict(op.adminDistrictNo(), "districtAmendSubmitEmail", values));
    out.addAll(mail.toUser(user.userId(), "licenseeAmendSubmitEmail", values, auditEventId));
    return out;
  }

  private static String text(Long n) {
    return n == null ? "" : Long.toString(n);
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }
}
