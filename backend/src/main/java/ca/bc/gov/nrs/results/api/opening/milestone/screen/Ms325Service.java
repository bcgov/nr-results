package ca.bc.gov.nrs.results.api.opening.milestone.screen;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.comment.CommentDao;
import ca.bc.gov.nrs.results.api.opening.comment.CommentOwner;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDeclaration;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS325 Milestones and RESULTS326 Authorization Confirmation ({@code Results325MilestonesAction},
 * {@code Results325MilestonesForm}, {@code Results325ButtonManager}, {@code Results326AuthorizationConfirm}).
 * Spec: docs/legacy/screens.md "M325 Milestones"; plsql-catalog.md §2.8 RESULTS_325_MILESTONES.
 *
 * <p>Server-side checks legacy applied only through the buttons (register S-items, see the hand-off):
 * Save and Undeclare need System Admin, Approval or Declaration (403); the opening status APP or FG
 * ({@code results.error.forbidden}); the RESULTS326 confirmation ({@code authorized}); the Declaration-user
 * ownership rule on Undeclare; Undeclare only of a declared milestone; the milestone must belong to the opening.
 * FG / NR without forest cover is DECLARE_EDITS' own rule. Undeclare also runs the key-changed test and the
 * write fence (legacy ran neither there).
 */
@Service
public class Ms325Service {

  public static final String SCREEN = "RESULTS325MILESTONESACTION";
  public static final String SAVE = SCREEN + "/Save";
  public static final String UPDATE = SCREEN + "/Update";
  public static final String UNDECLARE = SCREEN + "/Undeclare";
  public static final String AUTHORIZE_SCREEN = "RESULTS326AUTHORIZATIONCONFIRMACTION";
  public static final String AUTHORIZED = AUTHORIZE_SCREEN + "/Authorized";

  static final String PKG = "RESULTS_325_MILESTONES";
  static final String FORBIDDEN = "results.error.forbidden";
  static final String AUTHORIZATION_REQUIRED = "results.error.milestone.authorization.required";
  static final String MILESTONE_MODIFIED_MSG = "Milestone was modified.";

  /** Who is calling: the user and their canonical roles (legacy role flags are exact roles). */
  public record Caller(UserContext user, Set<String> roles) {
    Ms325Rules.Roles flags() {
      return Ms325Rules.Roles.of(roles);
    }
  }

  private final Ms325Dao dao;
  private final TombstoneService tombstones;
  private final OpeningWriteSupport writes;
  private final MilestoneDeclaration declarations;
  private final MilestoneRecalc recalc;
  private final AuditService audit;
  private final CommentDao comments;
  private final WebadeActions webade;
  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;

  @Autowired
  public Ms325Service(Ms325Dao dao, TombstoneService tombstones, OpeningWriteSupport writes,
      MilestoneDeclaration declarations, MilestoneRecalc recalc, AuditService audit, CommentDao comments,
      WebadeActions webade, NamedParameterJdbcTemplate jdbc) {
    this(dao, tombstones, writes, declarations, recalc, audit, comments, webade, jdbc, Clock.systemDefaultZone());
  }

  Ms325Service(Ms325Dao dao, TombstoneService tombstones, OpeningWriteSupport writes,
      MilestoneDeclaration declarations, MilestoneRecalc recalc, AuditService audit, CommentDao comments,
      WebadeActions webade, NamedParameterJdbcTemplate jdbc, Clock clock) {
    this.dao = dao;
    this.tombstones = tombstones;
    this.writes = writes;
    this.declarations = declarations;
    this.recalc = recalc;
    this.audit = audit;
    this.comments = comments;
    this.webade = webade;
    this.jdbc = jdbc;
    this.clock = clock;
  }

  // ── GET ─────────────────────────────────────────────────────────────

  /** {@code MAINLINE('GET')}: the tombstone view rules, then the grid with its comments and button states. */
  @Transactional(readOnly = true)
  public Ms325Views.Screen get(long openingId, Caller caller) {
    Tombstone t = tombstones.requireViewable(openingId, caller.user());
    String status = t.openingStatusCode();
    boolean saveEnabled = webade.can(SAVE) && t.editEnabled();
    boolean updateAction = webade.can(UPDATE);
    boolean undeclareAction = webade.can(UNDECLARE);
    Ms325Rules.Roles roles = caller.flags();
    String existInd = dao.forestCoverExistInd(openingId);
    String openingClient = t.keys().clientNumber();

    Map<String, List<Ms325Views.Comment>> byMilestone = new LinkedHashMap<>();
    for (Map<String, Object> c : dao.comments(openingId)) {
      byMilestone.computeIfAbsent(num(c.get("STOCKING_STANDARD_UNIT_ID")) + "|" + c.get("SILV_MILESTONE_TYPE_CODE"),
          k -> new ArrayList<>()).add(new Ms325Views.Comment(num(c.get("SILVICULTURE_COMMENT_ID")),
              str(c.get("COMMENT_DATE")), str(c.get("COMMENT_TEXT")), str(c.get("UPDATE_USERID")),
              num(c.get("REVISION_COUNT"))));
    }

    List<Ms325Views.Row> rows = new ArrayList<>();
    for (Map<String, Object> r : dao.rows(openingId)) {
      long ssu = num(r.get("STOCKING_STANDARD_UNIT_ID"));
      String type = str(r.get("SILV_MILESTONE_TYPE"));
      String declaredUserid = str(r.get("DECLARED_USERID"));
      String dueEarlyDate = str(r.get("DUE_EARLY_DATE"));
      String dueLateDate = str(r.get("DUE_LATE_DATE"));
      String early = number(r.get("EARLY_OFFSET_YEARS"));
      String late = number(r.get("LATE_OFFSET_YEARS"));
      Object rc = r.get("REVISION_COUNT");
      rows.add(new Ms325Views.Row(ssu, str(r.get("STANDARDS_UNIT_ID")), number(r.get("NET_AREA")), type,
          str(r.get("SILV_MILESTONE")), early, late, dueEarlyDate, dueLateDate,
          dueEarlyDate.isEmpty() ? early : dueEarlyDate, dueLateDate.isEmpty() ? late : dueLateDate,
          str(r.get("DECLARED_DATE")), declaredUserid, str(r.get("SUBMISSION_DATE")),
          str(r.get("EXTENT_FEASIBLE_DECLARED_IND")), str(r.get("COMMENT_IND")), existInd,
          rc == null ? null : num(rc),
          updateAction && Ms325Rules.updateEnabled(status, existInd, type, roles, saveEnabled),
          undeclareAction && Ms325Rules.undeclareEnabled(status, declaredUserid, roles, caller.user().userId(),
              openingClient, caller.user().clientNumber(), saveEnabled),
          List.copyOf(byMilestone.getOrDefault(ssu + "|" + type, List.of()))));
    }
    return new Ms325Views.Screen(openingId, dao.complianceRule(openingId), Ms325Rules.saveAllowed(status, saveEnabled),
        Ms325Rules.declaredDateDisabled(status), rows);
  }

  // ── RESULTS326 ──────────────────────────────────────────────────────

  /**
   * RESULTS326 "Authorized" ({@code setAuthorizationTokenInSession}): the token for (opening, licence, user).
   * Stateless: the client keeps it for the browser session and declares with {@code authorized: true}.
   */
  @Transactional(readOnly = true)
  public Ms325Views.Authorization authorize(long openingId, Caller caller) {
    requireDeclarer(caller);
    Tombstone t = tombstones.requireViewable(openingId, caller.user());
    return new Ms325Views.Authorization(Long.toString(openingId), t.keys().forestFileId(), caller.user().userId());
  }

  // ── Save (SAVE_ITEM) ────────────────────────────────────────────────

  /**
   * RESULTS325 Save: role and RESULTS326 checks, the form validators, the write template (key-changed test,
   * write fence), the status lock, then {@code MAINLINE('SAVE_ITEM')} (MIL event, CHANGE_ITEM,
   * UPDATE_CUTBLOCK_STATUS, recover, opening touch) and the changed comments, all in one transaction (register
   * T3), then the legacy re-GET.
   */
  @Transactional
  public Ms325Views.Screen declare(long openingId, Ms325Views.DeclareRequest req, Caller caller) {
    UserContext user = caller.user();
    requireDeclarer(caller);
    if (!req.authorized()) throw new BusinessRuleException(RuleViolation.error(AUTHORIZATION_REQUIRED));
    String type = blankToNull(req.silvMilestoneType());
    RuleViolation modified = RevisionCheck.modified(PKG, "CHANGE_ITEM", "STOCKING_MILESTONE");
    if (type == null || req.revisionCount() == null) throw new BusinessRuleException(modified);
    Tombstone t = tombstones.requireViewable(openingId, user);
    List<Map<String, Object>> found = dao.milestone(openingId, req.stockingStandardUnitId(), type);
    if (found.isEmpty()) throw new BusinessRuleException(modified);
    Map<String, Object> row = found.get(0);
    String rowDeclaredUserid = str(row.get("DECLARED_USERID"));
    List<Ms325Views.CommentInput> changed = req.comments() == null ? List.of()
        : req.comments().stream().filter(c -> c.commentText() != null && !c.commentText().isEmpty()).toList();

    Violations v = Ms325Rules.validateSave(req.declaredDate(), LocalDate.now(clock), caller.flags(),
        rowDeclaredUserid, user.userId(), t.keys().clientNumber(), user.clientNumber(),
        changed.stream().map(Ms325Views.CommentInput::commentText).toList());
    String ext = extentFeasible(req.extentFeasibleDeclaredInd(), str(row.get("EXTENT_FEASIBLE_DECLARED_IND")), v);
    v.throwIfAny();

    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    if (!Ms325Rules.declarable(op.openingStatusCode())) throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));

    // Results325MilestonesAction.handleSave: the declaring user only when the date changed.
    String declaredDate = req.declaredDate().trim();
    String declaredUserid = declaredDate.equals(str(row.get("DECLARED_DATE"))) ? rowDeclaredUserid : user.userId();

    AuditContext saved = audit.preserve();
    audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", MILESTONE_MODIFIED_MSG, user.userId())
        .withOpeningStatus(op.openingStatusCode()));
    declarations.declare(new MilestoneDeclaration.Declaration(openingId, req.stockingStandardUnitId(), type,
        LegacyValidators.parse(declaredDate), declaredUserid, ext, req.revisionCount(), null), user);
    recalc.updateCutblockStatus(openingId, user);
    audit.recover(saved);
    // MAINLINE's opening touch had no revision check; the loaded opening revision is checked here (R7).
    LockedWrite.update("the.opening")
        .where("opening_id", openingId)
        .revision(req.openingRevisionCount() == null ? op.openingRevisionCount() : req.openingRevisionCount())
        .by(user)
        .onConflict(RevisionCheck.modified(PKG, "MAINLINE", "OPENING"))
        .execute(jdbc);
    audit.stop();

    saveComments(req.stockingStandardUnitId(), type, changed, user);
    return get(openingId, caller);
  }

  /**
   * The comment popup's changes (legacy {@code Results132CommentEditorBean} SAVE per changed comment): ADD
   * ({@code RESULTS_MILESTONES.INSERT_COMMENT} shape) or CHANGE (comment_date reset, revision-checked,
   * {@code record.modified:RESULTS_132_COMMENT_EDITOR,CHANGE,SILVICULTURE_COMMENT}).
   */
  void saveComments(long ssu, String type, List<Ms325Views.CommentInput> changed, UserContext user) {
    CommentOwner owner = MilestoneDeclaration.milestoneOwner(ssu, type);
    RuleViolation commentModified = RevisionCheck.modified("RESULTS_132_COMMENT_EDITOR", "CHANGE",
        "SILVICULTURE_COMMENT");
    for (Ms325Views.CommentInput c : changed) {
      if (c.commentId() == null) {
        declarations.insertComment(ssu, type, c.commentText(), user);
        continue;
      }
      if (c.revisionCount() == null || !comments.linked(owner, CommentOwner.MILESTONE_TYPE, c.commentId())) {
        throw new BusinessRuleException(commentModified);
      }
      LockedWrite.update("the.silviculture_comment")
          .setSql("comment_date", "SYSDATE")
          .set("silv_comment_source_code", CommentOwner.SU)
          .set("silv_comment_type_code", CommentOwner.MILESTONE_TYPE)
          .set("comment_text", c.commentText())
          .where("silviculture_comment_id", c.commentId())
          .revision(c.revisionCount())
          .by(user)
          .onConflict(commentModified)
          .execute(jdbc);
    }
  }

  // ── Undeclare ───────────────────────────────────────────────────────

  /**
   * RESULTS325 Undeclare: role, note, the write template, status, declared and ownership checks, then
   * {@code MAINLINE('undeclare')} (MIL event with the screen's status, {@code RESULTS_MILESTONES.UNDECLARE},
   * recover) and the legacy re-GET.
   */
  @Transactional
  public Ms325Views.Screen undeclare(long openingId, Ms325Views.UndeclareRequest req, Caller caller) {
    UserContext user = caller.user();
    requireDeclarer(caller);
    new Violations().add(Ms325Rules.undeclareNote(req.undeclareReason())).throwIfAny();
    String type = blankToNull(req.silvMilestoneType());
    RuleViolation modified = RevisionCheck.modified("RESULTS_MILESTONES", "UNDECLARE", "STOCKING_MILESTONE");
    if (type == null || req.revisionCount() == null) throw new BusinessRuleException(modified);
    Tombstone t = tombstones.requireViewable(openingId, user);
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    if (!Ms325Rules.declarable(op.openingStatusCode())) throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    List<Map<String, Object>> found = dao.milestone(openingId, req.stockingStandardUnitId(), type);
    if (found.isEmpty()) throw new BusinessRuleException(modified);
    String declaredUserid = str(found.get(0).get("DECLARED_USERID"));
    if (declaredUserid.isEmpty()) throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    if (Ms325Rules.notOwner(caller.flags(), declaredUserid, user.userId(), t.keys().clientNumber(),
        user.clientNumber())) {
      throw new BusinessRuleException(RuleViolation.error(Ms325Rules.OWNERSHIP));
    }

    AuditContext saved = audit.preserve();
    audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", MILESTONE_MODIFIED_MSG, user.userId())
        .withOpeningStatus(op.openingStatusCode()));
    declarations.undeclare(openingId, req.stockingStandardUnitId(), type, req.undeclareReason(), req.revisionCount(),
        req.openingRevisionCount() == null ? op.openingRevisionCount() : req.openingRevisionCount(), user);
    audit.recover(saved);
    audit.stop();
    return get(openingId, caller);
  }

  // ── helpers ─────────────────────────────────────────────────────────

  /** "must have correct level of privilege" (System Admin, Approval or Declaration): 403 otherwise. */
  static void requireDeclarer(Caller caller) {
    if (!caller.flags().mayDeclare()) {
      throw new AccessDeniedException("Milestone declarations need System Admin, Approval or Declaration");
    }
  }

  /**
   * DEP: 'Y' / 'N' as sent; null or "" keeps the row's value (legacy posted the row's hidden value for non-FG
   * rows); anything else is "Invalid DEP.".
   */
  static String extentFeasible(String requested, String current, Violations v) {
    if (requested == null || requested.isEmpty()) return current.isEmpty() ? "N" : current;
    if ("Y".equals(requested) || "N".equals(requested)) return requested;
    v.add(RuleViolation.fieldError("extentFeasibleDeclaredInd", "results.web.error.invalid.value", "DEP"));
    return current;
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s.trim();
  }

  private static String str(Object o) {
    return o == null ? "" : o.toString();
  }

  private static long num(Object o) {
    return ((Number) o).longValue();
  }

  /** A NUMBER as the legacy JDBC adaptor showed it (plain digits, no trailing zeros), "" for NULL. */
  static String number(Object o) {
    if (o == null) return "";
    BigDecimal d = o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    return d.signum() == 0 ? "0" : d.stripTrailingZeros().toPlainString();
  }
}
