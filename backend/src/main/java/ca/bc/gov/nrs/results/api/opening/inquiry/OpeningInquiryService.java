package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailOpenings;
import ca.bc.gov.nrs.results.api.opening.tombstone.AreaFormat;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS301 Opening Inquiry: {@code RESULTS_301_OPENING_INQUIRY.MAINLINE} with
 * {@code GET}, {@code SAVE} (CHANGE) and {@code CHANGE_STATUS} (Retire), re-implemented
 * on the tables (decision D2). {@code REMOVE} (Delete) is a separate screen piece
 * ({@code RESULTS_DELETE_OPENING}).
 */
@Service
public class OpeningInquiryService {

  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String NO_EXHIBIT = "results.web.warning.save.success.no.exhibit.included";
  static final String UPD_DESCRIPTION = "Opening/Tenure Online Entry";
  static final String RET_DESCRIPTION = "Opening status is set to Retired.";

  /** Save disabled (getSaveDisabled, form lines 750-758). */
  static final Set<String> SAVE_LOCKED = Set.of("RET", "AMG");
  /** Retire disabled (getRetireDisabled, lines 716-748); RMD "will support legacy". */
  static final Set<String> RETIRE_LOCKED = Set.of("RMD", "RET", "SUB", "AMG");

  private final OpeningInquiryDao dao;
  private final TombstoneService tombstones;
  private final OpeningWriteSupport writes;
  private final AuditService audit;
  private final OpeningCategoryMilestones milestones;
  private final ExhibitAGeometry exhibitA;
  private final CodeListService codes;
  private final MessageSource messages;
  private final String summaryReportUrl;
  private final Clock clock;
  /** Legacy retire e-mails (null in unit tests that don't cover them). */
  private final MailNotifier mail;

  @org.springframework.beans.factory.annotation.Autowired
  public OpeningInquiryService(OpeningInquiryDao dao, TombstoneService tombstones, OpeningWriteSupport writes,
      AuditService audit, OpeningCategoryMilestones milestones, ExhibitAGeometry exhibitA, CodeListService codes,
      MessageSource messages, @Value("${results.opening.summary-report-url:}") String summaryReportUrl,
      MailNotifier mail) {
    this(dao, tombstones, writes, audit, milestones, exhibitA, codes, messages, summaryReportUrl,
        Clock.systemDefaultZone(), mail);
  }

  OpeningInquiryService(OpeningInquiryDao dao, TombstoneService tombstones, OpeningWriteSupport writes,
      AuditService audit, OpeningCategoryMilestones milestones, ExhibitAGeometry exhibitA, CodeListService codes,
      MessageSource messages, String summaryReportUrl, Clock clock) {
    this(dao, tombstones, writes, audit, milestones, exhibitA, codes, messages, summaryReportUrl, clock, null);
  }

  OpeningInquiryService(OpeningInquiryDao dao, TombstoneService tombstones, OpeningWriteSupport writes,
      AuditService audit, OpeningCategoryMilestones milestones, ExhibitAGeometry exhibitA, CodeListService codes,
      MessageSource messages, String summaryReportUrl, Clock clock, MailNotifier mail) {
    this.mail = mail;
    this.dao = dao;
    this.tombstones = tombstones;
    this.writes = writes;
    this.audit = audit;
    this.milestones = milestones;
    this.exhibitA = exhibitA;
    this.codes = codes;
    this.messages = messages;
    this.summaryReportUrl = summaryReportUrl;
    this.clock = clock;
  }

  // ---------------------------------------------------------------- GET

  /** {@code MAINLINE('GET')}: the tombstone's view security first, then the local GET. */
  @Transactional(readOnly = true)
  public OpeningInquiry get(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return load(openingId);
  }

  /** The local GET (body lines 159-538). */
  OpeningInquiry load(long openingId) {
    OpeningInquiryDao.Tsb tsb = dao.tsb(openingId);
    OpeningInquiryDao.Header h = dao.header(openingId);
    String regen = dao.overdueInd(openingId, "RG");
    String postHarv = dao.overdueInd(openingId, "PH");
    String freeGrow = dao.overdueInd(openingId, "FG");
    String comment = dao.commentInd(openingId);
    String spatialDate = dao.spSpatialDate(openingId);
    String bcts = dao.bcTimberSales(openingId);
    String amendment = dao.currentAmendment(openingId);
    OpeningInquiry.Milestones ms = milestoneInformation(dao.milestoneGroups(openingId));
    List<OpeningInquiry.MapImage> maps = dao.maps(openingId);
    String frpa = dao.frpaAppInd(openingId);
    return new OpeningInquiry(openingId, nz(h.openingNumber1()), nz(h.openingNumber2()), nz(h.openingNumber3()),
        nz(h.openingNumber4()), nz(h.licenseeOpeningId()), nz(h.spExemptInd()), nz(h.openCategoryCode()),
        nz(h.openCategoryDesc()), nz(h.tenureAdminOrgNo()), nz(h.tenureAdminOrgDesc()), nz(h.tenureTypeCode()),
        nz(h.tenureTypeDesc()), nz(h.blockStatusSt()), nz(h.blockStatusDesc()), nz(h.adminDistrictNo()),
        nz(h.adminDistrictDesc()), nz(tsb.number()), nz(tsb.descriptionDisplay()), nz(tsb.displayOnly()),
        nz(h.mgmtUnitTypeCode()), nz(h.mgmtUnitTypeDesc()), nz(h.mgmtUnitId()), nz(h.mgmtUnitIdDesc()),
        nz(h.actHarvStartDt()), nz(h.prevStandTypeCode()), nz(h.prevTreeSpp1Code()), nz(h.prevTreeSpp2Code()),
        nz(h.ageClassCode()), nz(h.prevHeightClassCode()), nz(h.prevStockingClassCode()), nz(h.prevSiteIndex()),
        nz(h.prevSiteIndexSourceCode()), nz(h.maxAllowPermntAccessPct()), nz(h.openingGrossArea()),
        nz(h.updateUserid()), nz(h.updateTimestamp()), h.revisionCount(), nz(h.distAdminZone()),
        nz(h.openingLocnName()), nz(h.originalApproval()), postHarv, regen, freeGrow, comment, nz(spatialDate),
        spatialDate != null ? "SP" : "", spatialDate != null ? "Y" : "N", nz(bcts), nz(amendment), ms, frpa, maps,
        List.of());
  }

  /** {@code GET_MILESTONE_INFORMATION} (lines 10-86): a type is "declared" when every SU's milestone is. */
  static OpeningInquiry.Milestones milestoneInformation(List<OpeningInquiryDao.MilestoneGroup> groups) {
    String phInd = "N";
    String phDate = "";
    String rgDue = "";
    String rgInd = "N";
    String rgDate = "";
    String rgOffset = "";
    String fgDue = "";
    String fgInd = "N";
    String fgDate = "";
    String fgOffset = "";
    String extent = "N";
    for (OpeningInquiryDao.MilestoneGroup g : groups) {
      boolean all = g.milestoneCount() == g.declaredCount();
      switch (g.type()) {
        case "PH" -> {
          if (all) {
            phDate = nz(g.declaredDate());
            phInd = "Y";
          }
        }
        case "RG" -> {
          rgDue = nz(g.dueLateMonth());
          rgOffset = nz(g.lateOffsetYears());
          if (all) {
            rgDate = nz(g.declaredDate());
            rgInd = "Y";
          }
        }
        case "FG" -> {
          fgDue = nz(g.dueLateMonth());
          fgOffset = nz(g.lateOffsetYears());
          extent = nz(g.extentFeasibleDeclaredInd());
          if (all) {
            fgDate = nz(g.declaredDate());
            fgInd = "Y";
          }
        }
        default -> {
          // only FG, PH, RG are selected
        }
      }
    }
    return new OpeningInquiry.Milestones(phInd, phDate, rgDue, rgInd, rgDate, rgOffset, fgDue, fgInd, fgDate,
        fgOffset, extent);
  }

  // ---------------------------------------------------------------- SAVE

  /**
   * Save: form formats and validators, the key-changed test and write fence, the
   * button's status lock, then {@code MAINLINE('SAVE')} / {@code CHANGE}, all in one
   * transaction; returns the re-read screen with "Save successful.".
   */
  @Transactional
  public OpeningInquiry save(long openingId, OpeningInquirySaveRequest req, UserContext user) {
    OpeningInquiryDao.Header loaded;
    try {
      loaded = dao.header(openingId);
    } catch (EmptyResultDataAccessException e) {
      throw new BusinessRuleException(RevisionCheck.modified2()); // deleted meanwhile
    }
    OpeningInquiryDao.Tsb tsb = dao.tsb(openingId);
    boolean sysAdmin = ResultsRoles.SYSTEM_ADMIN.equals(user.effectiveRole());
    boolean tsbEditable = "N".equals(tsb.displayOnly());
    boolean exhibitAShown = nz(loaded.openCategoryCode()).endsWith("WL");

    // Controls that were disabled/hidden for this user were not posted: the loaded value stands.
    OpeningInquiryForm.Values posted = new OpeningInquiryForm.Values(nz(req.openingNumber1()),
        nz(req.openingNumber2()), nz(req.openingNumber3()), nz(req.openingNumber4()), nz(req.licenseeOpeningId()),
        sysAdmin ? nz(req.spExemptInd()) : nz(loaded.spExemptInd()), nz(req.openingStatusCode()),
        nz(req.openCategoryCode()), nz(req.distAdminZone()), tsbEditable ? nz(req.tsbNumber()) : nz(tsb.number()),
        nz(req.prevStandTypeCode()), nz(req.prevTreeSpp1Code()), nz(req.prevTreeSpp2Code()), nz(req.ageClassCode()),
        nz(req.prevHeightClassCode()), nz(req.prevStockingClassCode()), nz(req.prevSiteIndex()),
        nz(req.prevSiteIndexSourceCode()), nz(req.maxAllowPermntAccessPct()), nz(req.openingGrossArea()),
        exhibitAShown && "Y".equals(req.includeExhibitAInd()) ? "Y" : "N");
    OpeningInquiryForm.Values v = OpeningInquiryForm.forceFormats(posted);
    OpeningInquiryForm.Loaded exempt = new OpeningInquiryForm.Loaded(nz(loaded.prevStandTypeCode()),
        nz(loaded.openCategoryCode()), nz(loaded.prevTreeSpp1Code()), nz(loaded.prevTreeSpp2Code()),
        nz(loaded.ageClassCode()), nz(loaded.prevHeightClassCode()), nz(loaded.prevStockingClassCode()),
        nz(loaded.prevSiteIndexSourceCode()), nz(tsb.number()));
    TombstoneKeys loadedKeys = req.keyCheck() == null || req.keyCheck().loaded() == null ? TombstoneKeys.EMPTY
        : req.keyCheck().loaded();
    OpeningInquiryForm.validate(v, exempt, loadedKeys.cutBlockId(), codes::list, LocalDate.now(clock))
        .throwIfAny();

    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    if (SAVE_LOCKED.contains(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
    String status = statusEnabled(user, op.openingStatusCode(), dao.narArea(openingId))
        && Set.of("APP", "FG").contains(v.openingStatusCode()) ? v.openingStatusCode() : op.openingStatusCode();

    // MAINLINE('SAVE'): the UPD event (status passed as 'APP', even for AMD/SUB/AMG/FG) before CHANGE.
    if (OpeningMapsheet.openingCanBeUpdated(status)) {
      audit.startEvent(AuditEventRequest.forOpening(openingId, "UPD", UPD_DESCRIPTION, user.userId())
          .withOpeningStatus("APP"));
    }
    change(openingId, req.revisionCount(), v, status, tsbEditable, user);

    List<UiMessage> msgs = new ArrayList<>();
    msgs.add(UiMessage.info(text(SAVE_SUCCESS)));
    OpeningInquiry after = load(openingId);
    // handleSave added NO_EXHIBIT ("No map rendered until standard unit map has been generated.") when the
    // re-read category is WL and the box was checked; the maps are live now (phase 10), so it is not shown.
    return after.withMessages(msgs);
  }

  /** {@code CHANGE} (body lines 546-775): the rules (all reported together), then the writes. */
  void change(long openingId, Long revisionCount, OpeningInquiryForm.Values v, String status, boolean tsbEditable,
      UserContext user) {
    BigDecimal gross = number(v.openingGrossArea());
    OpeningMapsheet.Parsed mapsheet = OpeningMapsheet.parse(v.openingNumber1(), v.openingNumber2(),
        v.openingNumber3(), v.openingNumber4());

    Violations rules = new Violations();
    rules.add(tenureForCategory(openingId, v.openCategoryCode()));
    rules.add(grossNotLessThanNetAreas(gross, dao.sumSsuNetArea(openingId)));
    rules.add(grossInTolerance(gross, dao.exhibitAArea(openingId)));
    rules.add(duplicateOpening(openingId, mapsheet));
    rules.throwIfAny();

    if (revisionCount == null) {
      throw new BusinessRuleException(RevisionCheck.modified("results_301_opening_inquiry", "CHANGE", "OPENING"));
    }
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    dao.updateHeader(openingId, revisionCount, new OpeningInquiryDao.HeaderUpdate(emptyToNull(v.tsbNumber()),
        tsbEditable, mapsheet, emptyToNull(v.licenseeOpeningId()), emptyToNull(v.openCategoryCode()), status,
        emptyToNull(v.prevStandTypeCode()), emptyToNull(v.prevTreeSpp1Code()), emptyToNull(v.prevTreeSpp2Code()),
        emptyToNull(v.ageClassCode()), emptyToNull(v.prevHeightClassCode()), emptyToNull(v.prevStockingClassCode()),
        number(v.prevSiteIndex()), emptyToNull(v.prevSiteIndexSourceCode()), number(v.maxAllowPermntAccessPct()),
        emptyToNull(v.distAdminZone())), user);
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));

    // PTWEB 43074: recompute the milestone due dates for the (saved) category.
    milestones.recalculate(openingId, user);

    // Gross area on every CBOA row (no audit columns, no revision), audited by the CBOA trigger.
    List<Map<String, Object>> cboa = dao.lockCboaRows(openingId);
    dao.setCboaGrossArea(openingId, gross);
    for (Map<String, Object> row : cboa) {
      audit.record("CUT_BLOCK_OPEN_ADMIN", "U", row, dao.cboaRow(row.get("CUT_BLOCK_OPEN_ADMIN_ID")));
    }
    if (dao.updateCutBlockSpExempt(openingId, emptyToNull(v.spExemptInd()), user) > 1) {
      throw new BusinessRuleException(
          RevisionCheck.modified("RESULTS_301_OPENING_INQUIRY", "CHANGE", "CUT_BLOCK_OPEN_ADMIN"));
    }
    if ("Y".equals(v.includeExhibitAInd())) {
      exhibitA.createOpeningGeometry(openingId, user);
    }
  }

  /** CHANGE rule 1: a blank-tenure opening may not take a category that requires tenure. */
  RuleViolation tenureForCategory(long openingId, String category) {
    return dao.hasBlankCboaRow(openingId) && dao.isSitePlanCategory(emptyToNull(category))
        ? RuleViolation.error("results.web.usr.database.open.category.code") : null;
  }

  /** CHANGE rule 2: {@code P_OPENING_GROSS_AREA < SUM(ssu.net_area)} (NULL sum: no error). */
  static RuleViolation grossNotLessThanNetAreas(BigDecimal gross, BigDecimal netSum) {
    return gross != null && netSum != null && gross.compareTo(netSum) < 0
        ? RuleViolation.error("results.web.usr.database.gross.area.lessthan") : null;
  }

  /** CHANGE rule 3: {@code IS_GROSS_AREA_IN_TOLERANCE(gross, P_EXHIBIT_A_AREA)}. */
  static RuleViolation grossInTolerance(BigDecimal gross, BigDecimal exhibitA) {
    return OpeningMapsheet.grossAreaInTolerance(gross, exhibitA) ? null
        : RuleViolation.error("results.web.usr.database.gross.area.tolerance");
  }

  /** CHANGE rule 4: a complete mapsheet number that belongs to another opening. */
  RuleViolation duplicateOpening(long openingId, OpeningMapsheet.Parsed mapsheet) {
    if (!mapsheet.complete()) return null;
    Long other = dao.openingIdFromMapsheet(mapsheet);
    return other != null && other != openingId ? RuleViolation.error("results.web.usr.database.record.DupOpening")
        : null;
  }

  /**
   * {@code getOpeningStatusEnabled} (form lines 1026-1053): the APP/FG select is enabled when
   * the NAR area (as the tombstone shows it, one decimal) is 0 or blank, the user has
   * APPROVAL authority or higher, and the status is APP or FG.
   */
  static boolean statusEnabled(UserContext user, String status, BigDecimal narArea) {
    String shown = AreaFormat.oneDecimal(narArea);
    double nar = shown == null || shown.isBlank() ? 0.0 : Double.parseDouble(shown);
    if (nar > 0.0) return false;
    if (!ResultsRoles.hasAuthority(user.effectiveRole(), ResultsRoles.APPROVAL)) return false;
    return "APP".equalsIgnoreCase(status) || "FG".equalsIgnoreCase(status);
  }

  // ---------------------------------------------------------------- RETIRE

  /**
   * Retire ({@code MAINLINE('CHANGE_STATUS')} with status RET): RET event, its id
   * (legacy {@code P_AUDIT_EVENT_ID}, for the e-mails), then the locked status update.
   * The button's rules (status, SYSTEM_ADMIN or APPROVAL in the opening's district) are
   * re-checked here because the API is callable without the screen.
   */
  @Transactional
  public OpeningInquiry retire(long openingId, RetireRequest req, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    if (RETIRE_LOCKED.contains(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
    if (!retireAllowed(user, dao.adminDistrictNo(openingId))) {
      throw new AccessDeniedException("Retire is limited to System Admin, or Approval in the opening's district.");
    }
    audit.startEvent(AuditEventRequest.forOpening(openingId, "RET", RET_DESCRIPTION, user.userId()));
    Long auditEventId = dao.maxAuditEventId(openingId); // legacy P_AUDIT_EVENT_ID, for the user e-mail
    if (req.revisionCount() == null) {
      throw new BusinessRuleException(RevisionCheck.modified("results_301_opening_inquiry", "MAINLINE", "OPENING"));
    }
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    dao.updateStatus(openingId, req.revisionCount(), "RET", user);
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
    List<UiMessage> out = new ArrayList<>();
    out.add(UiMessage.info(text(SAVE_SUCCESS)));
    out.addAll(sendRetireEmails(openingId, auditEventId, user));
    return load(openingId).withMessages(List.copyOf(out));
  }

  /**
   * Legacy {@code sendEmailNotification} (Results301OpeningInquiryAction.java:513-563), after "Save
   * successful.": {@code hqOpeningRemovalEmail} to HQ (org unit 1617), then
   * {@code licenseeOpeningRemovalEmail} to the retiring user (despite its name), whose outcome is written
   * to the RET audit event. Both are sent after the commit; a missing address is a confirmation warning.
   * Licence / CP / block are the opening's prime licence read from the tables (legacy: the posted
   * tombstone {@code p_new_*} fields, which equal them after the key-changed check).
   * {@code illrOpeningRemovalEmail} was never sent.
   */
  private List<UiMessage> sendRetireEmails(long openingId, Long auditEventId, UserContext user) {
    if (mail == null) return List.of();
    MailOpenings.OpeningMailFacts op = mail.openingFacts(openingId);
    Map<String, String> values = new java.util.LinkedHashMap<>();
    values.put("OPENING_ID", Long.toString(openingId));
    values.put("SUBMITTER", user.userId());
    values.put("DATE", mail.today());
    values.put("LICENSE", op.forestFileId());
    values.put("CUTTING-PERMIT", op.cuttingPermitId());
    values.put("BLOCK", op.cutBlockId());
    List<UiMessage> out = new ArrayList<>(mail.toHq("hqOpeningRemovalEmail", values));
    out.addAll(mail.toUser(user.userId(), "licenseeOpeningRemovalEmail", values, auditEventId));
    return out;
  }

  /**
   * The role half of {@code getRetireDisabled} / {@code getDeleteEnabled}: SYSTEM_ADMIN, or
   * APPROVAL whose org unit is the opening's ({@code P_ORG_UNIT_NO} = admin district).
   */
  static boolean retireAllowed(UserContext user, Long openingOrgUnitNo) {
    String role = user.effectiveRole();
    if (ResultsRoles.SYSTEM_ADMIN.equals(role)) return true;
    if (!ResultsRoles.APPROVAL.equals(role)) return false;
    return user.orgUnitNo() != null && user.orgUnitNo().equals(openingOrgUnitNo);
  }

  // ---------------------------------------------------------------- Summary Report

  /**
   * "Summary Report": {@code results.opening.summary.report.url} +
   * {@code &p_opening_id=<id>&p_dist_num=<admin district>} (JCRS Opening Summary).
   * Null when the URL is not configured for the environment.
   */
  @Transactional(readOnly = true)
  public String summaryReportUrl(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    if (summaryReportUrl == null || summaryReportUrl.isBlank()) return null;
    Long district = dao.adminDistrictNo(openingId);
    return summaryReportUrl + "&p_opening_id=" + openingId + "&p_dist_num=" + (district == null ? "" : district);
  }

  // ---------------------------------------------------------------- helpers

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  /** Oracle {@code TO_NUMBER} of a validated value; "" is NULL. A value Java accepted but Oracle would not is a 400. */
  static BigDecimal number(String s) {
    if (s == null || s.trim().isEmpty()) return null;
    try {
      return new BigDecimal(s.trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Invalid number: " + s);
    }
  }

  static String emptyToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }
}
