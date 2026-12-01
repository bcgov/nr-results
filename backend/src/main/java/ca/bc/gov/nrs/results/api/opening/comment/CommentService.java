package ca.bc.gov.nrs.results.api.opening.comment;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS130 Comment Summary, RESULTS131 Comment List and RESULTS132 Comment
 * Editor, for any comment owner ({@link CommentOwner}: opening, standards
 * unit, SU milestone, activity, project). Ports the three packages as table
 * SQL ({@link CommentDao}) and the Struts forms' validators ({@link CommentRules}).
 *
 * <p>Legacy differences, on purpose:
 * <ul>
 *   <li>Every call first runs the opening's view security
 *       ({@code TombstoneService.requireViewable}); legacy reached these screens
 *       only from an opening already shown.</li>
 *   <li>An SU / activity / comment id must belong to the opening in the URL
 *       (legacy trusted the session bucket).</li>
 *   <li>Writes check {@code USER_CAN_UPDATE_OPENING} ({@link #ENFORCE_UPDATE_FENCE};
 *       legacy comments had no opening security at all, see the ruling in the
 *       hand-off) and the getSaveAllowed locks (type STOCKING, status Retired /
 *       Amalgamate), which legacy applied only by disabling the buttons.</li>
 *   <li>A stale CHANGE or a REMOVE that finds nothing rolls back with the
 *       legacy message instead of continuing (R7).</li>
 * </ul>
 */
@Service
public class CommentService {

  /** Migration-plan convention 5 (write fence on every opening write). Legacy had none for comments. */
  static final boolean ENFORCE_UPDATE_FENCE = true;

  static final String PKG_130 = "RESULTS_130_COMMENT_SUMMARY";
  static final String PKG_131 = "RESULTS_131_COMMENT_LIST";
  static final String PKG_132 = "RESULTS_132_COMMENT_EDITOR";

  static final String OPENING_TABLES =
      "OPENING or CUT_BLOCK_OPEN_ADMIN or OPENING_STATUS_CODE or FOREST_FILE_CLIENT or V_CLIENT_PUBLIC or ORG_UNIT";
  static final String PROJECT_TABLES = "SILVICULTURE_PROJECT or SILV_PROJECT_STATUS_CODE or V_CLIENT_PUBLIC or ORG_UNIT";

  /** Oracle's SQLCODE for TOO_MANY_ROWS, which the packages appended to record.toomany. */
  static final String TOO_MANY_ROWS = "-1422";

  static final RuleViolation FORBIDDEN = RuleViolation.error("results.error.forbidden");

  private final CommentDao dao;
  private final TombstoneService tombstone;
  private final ResultsAccessGuard guard;
  private final NamedParameterJdbcTemplate jdbc;

  public CommentService(CommentDao dao, TombstoneService tombstone, ResultsAccessGuard guard,
      NamedParameterJdbcTemplate jdbc) {
    this.dao = dao;
    this.tombstone = tombstone;
    this.guard = guard;
    this.jdbc = jdbc;
  }

  // ── RESULTS130 ───────────────────────────────────────────────────────

  /** RESULTS_130_COMMENT_SUMMARY.GET: header and the OPEN comment types with Yes/No. */
  @Transactional(readOnly = true)
  public CommentViews.Summary summary(long openingId, UserContext user) {
    tombstone.requireViewable(openingId, user);
    CommentHeader header = one(dao.openingHeader(openingId), PKG_130, OPENING_TABLES);
    return new CommentViews.Summary(header, dao.summaryTypes(openingId));
  }

  // ── RESULTS131 ───────────────────────────────────────────────────────

  /**
   * RESULTS131 Go (and the auto-load on entry): the source/type combination
   * check, then RESULTS_131_COMMENT_LIST.GET.
   */
  @Transactional(readOnly = true)
  public CommentViews.ListView list(long openingId, CommentOwner owner, String type, UserContext user) {
    tombstone.requireViewable(openingId, user);
    String t = CommentOwner.blankToNull(type);
    new Violations().add(CommentRules.sourceTypeCombination(owner.source(), t, dao::commentTypeSourceXref))
        .throwIfAny();
    CommentHeader header = listHeader(openingId, owner);
    return new CommentViews.ListView(header, owner.source(), t, statusLocked(header), dao.list(owner, t));
  }

  /**
   * The 131 header: the first non-null key wins (SU, activity, project, else
   * the opening), whatever the source.
   */
  CommentHeader listHeader(long openingId, CommentOwner owner) {
    if (owner.stockingStandardUnitId() != null) {
      return ownedBy(openingId, one(dao.stockingUnitHeader(owner.stockingStandardUnitId()), PKG_131,
          OPENING_TABLES + " or STOCKING_STANDARD_UNIT"), PKG_131, "STOCKING_STANDARD_UNIT");
    }
    if (owner.activityTreatmentUnitId() != null) {
      return ownedBy(openingId, one(dao.activityHeader(owner.activityTreatmentUnitId()), PKG_131,
          OPENING_TABLES + " or ACTIVITY_TREATMENT_UNIT"), PKG_131, "ACTIVITY_TREATMENT_UNIT");
    }
    if (owner.silvicultureProjectId() != null) {
      return one(dao.projectHeader(owner.silvicultureProjectId()), PKG_131, PROJECT_TABLES);
    }
    return one(dao.openingHeader(openingId), PKG_131, OPENING_TABLES);
  }

  // ── RESULTS132 ───────────────────────────────────────────────────────

  /**
   * RESULTS131 Add New: the combination and type-mandatory validators, then a
   * blank RESULTS132 (GET without a comment id).
   */
  @Transactional(readOnly = true)
  public CommentViews.Detail newComment(long openingId, CommentOwner owner, String type, UserContext user) {
    tombstone.requireViewable(openingId, user);
    String t = CommentOwner.blankToNull(type);
    new Violations()
        .add(CommentRules.sourceTypeCombination(owner.source(), t, dao::commentTypeSourceXref))
        .add(CommentRules.typeMandatory(t))
        .throwIfAny();
    return detail(openingId, owner, t, null);
  }

  /** RESULTS131 Details / RESULTS132 entry: RESULTS_132_COMMENT_EDITOR.GET of one comment. */
  @Transactional(readOnly = true)
  public CommentViews.Detail get(long openingId, CommentOwner owner, String type, long commentId, UserContext user) {
    tombstone.requireViewable(openingId, user);
    return detail(openingId, owner, CommentOwner.blankToNull(type), commentId);
  }

  /** RESULTS_132_COMMENT_EDITOR.GET: required keys, header by source, type description, the comment. */
  CommentViews.Detail detail(long openingId, CommentOwner owner, String type, Long commentId) {
    String missing = CommentRules.missingKeyTable(owner, type, CommentRules.Op.GET);
    if (missing != null) throw new BusinessRuleException(CommentRules.missing(missing));
    CommentHeader header = editorHeader(openingId, owner, type);
    List<String> desc = dao.typeDescription(type);
    if (desc.isEmpty()) throw new BusinessRuleException(invalid(PKG_132, "SILV_COMMENT_TYPE_CODE"));
    String date = null;
    String userid = null;
    String text = null;
    Long revision = null;
    if (commentId != null) {
      List<Map<String, Object>> rows = dao.linked(owner, type, commentId) ? dao.comment(commentId) : List.of();
      if (rows.isEmpty()) throw new BusinessRuleException(invalid(PKG_132, "SILVICULTURE_COMMENT"));
      Map<String, Object> r = rows.get(0);
      date = (String) r.get("COMMENT_DATE");
      userid = (String) r.get("UPDATE_USERID");
      text = (String) r.get("COMMENT_TEXT");
      revision = ((Number) r.get("REVISION_COUNT")).longValue();
    }
    return new CommentViews.Detail(header, owner.source(), type, desc.get(0), owner.silvMilestoneType(), commentId,
        date, userid, text, revision, statusLocked(header));
  }

  /** The 132 header: chosen by source (an SU comment without a type gets no header, as legacy). */
  CommentHeader editorHeader(long openingId, CommentOwner owner, String type) {
    String src = owner.source() == null ? "" : owner.source();
    switch (src) {
      case CommentOwner.SU -> {
        if (type == null || owner.stockingStandardUnitId() == null) return emptyHeader();
        return ownedBy(openingId, one(dao.stockingUnitHeader(owner.stockingStandardUnitId()), PKG_132,
            OPENING_TABLES + " or STOCKING_STANDARD_UNIT"), PKG_132, "STOCKING_STANDARD_UNIT");
      }
      case CommentOwner.RSLT -> {
        if (owner.activityTreatmentUnitId() == null) return emptyHeader();
        return ownedBy(openingId, one(dao.activityHeader(owner.activityTreatmentUnitId()), PKG_132,
            OPENING_TABLES + " or ACTIVITY_TREATMENT_UNIT"), PKG_132, "ACTIVITY_TREATMENT_UNIT");
      }
      case CommentOwner.OPEN -> {
        return one(dao.openingHeader(openingId), PKG_132, OPENING_TABLES);
      }
      case CommentOwner.PROJ -> {
        if (owner.silvicultureProjectId() == null) return emptyHeader();
        return one(dao.projectHeader(owner.silvicultureProjectId()), PKG_132, PROJECT_TABLES);
      }
      default -> {
        return emptyHeader();
      }
    }
  }

  /**
   * RESULTS132 Save: the form validators, the write fence and locks, then
   * RESULTS_132_COMMENT_EDITOR.SAVE (ADD when {@code revisionCount} is null,
   * else CHANGE of {@code commentId}), then the legacy re-GET.
   */
  @Transactional
  public CommentViews.Detail save(long openingId, Long commentId, CommentViews.SaveRequest req, UserContext user) {
    new Violations()
        .add(CommentRules.commentEntered(req.commentText()))
        .add(CommentRules.commentLength(req.commentText()))
        .throwIfAny();
    CommentOwner owner = req.owner(openingId);
    String type = CommentOwner.blankToNull(req.type());
    beginWrite(openingId, owner, type, user);
    // The FK SILVC_SCX_FK rejected other combinations with an Oracle error; the 131 message is shown instead.
    if (!CommentRules.hasAValue(dao.commentTypeSourceXref(owner.source(), type))) {
      throw new BusinessRuleException(RuleViolation.fieldError("type", "results.web.error.invalid.value",
          CommentRules.COMBINATION_LABEL));
    }
    long id;
    if (req.revisionCount() == null) {
      id = add(owner, type, req.commentText(), user);
    } else {
      if (commentId == null) throw new BusinessRuleException(RevisionCheck.modified2());
      id = commentId;
      change(owner, type, id, req.revisionCount(), req.commentText(), user);
    }
    return detail(openingId, owner, type, id);
  }

  /**
   * ADD: {@code silvc_seq} first, the required keys, then the comment and its
   * link row in one transaction.
   */
  long add(CommentOwner owner, String type, String text, UserContext user) {
    long id = dao.nextCommentId();
    String missing = CommentRules.missingKeyTable(owner, type, CommentRules.Op.ADD);
    if (missing != null) throw new BusinessRuleException(CommentRules.missing(missing));
    if (CommentDao.LinkKey.of(owner, type) == null) {
      // Legacy inserted nothing and then failed the re-GET on SILVICULTURE_COMMENT.
      throw new BusinessRuleException(invalid(PKG_132, "SILVICULTURE_COMMENT"));
    }
    dao.insertComment(id, owner.source(), type, text, user);
    dao.insertLink(owner, type, id);
    return id;
  }

  /**
   * CHANGE: comment_date reset to SYSDATE, source/type/text, user, revision + 1,
   * {@code WHERE id AND revision_count}; no row is
   * {@code record.modified:RESULTS_132_COMMENT_EDITOR,CHANGE,SILVICULTURE_COMMENT}.
   */
  void change(CommentOwner owner, String type, long id, long revisionCount, String text, UserContext user) {
    RuleViolation modified = RevisionCheck.modified(PKG_132, "CHANGE", "SILVICULTURE_COMMENT");
    if (!dao.linked(owner, type, id)) throw new BusinessRuleException(modified);
    LockedWrite.update("the.silviculture_comment")
        .setSql("comment_date", "SYSDATE")
        .set("silv_comment_source_code", owner.source())
        .set("silv_comment_type_code", type)
        .set("comment_text", text)
        .where("silviculture_comment_id", id)
        .revision(revisionCount)
        .by(user)
        .onConflict(modified)
        .execute(jdbc);
  }

  /**
   * RESULTS132 Delete ({@code REMOVE}): required keys, the link row of the
   * owner, then the comment; either finding no row is {@code record.modified2}.
   * No revision check (legacy had none on delete).
   */
  @Transactional
  public void delete(long openingId, CommentOwner owner, String type, long commentId, UserContext user) {
    String t = CommentOwner.blankToNull(type);
    beginWrite(openingId, owner, t, user);
    String missing = CommentRules.missingKeyTable(owner, t, CommentRules.Op.REMOVE);
    if (missing != null) throw new BusinessRuleException(CommentRules.missing(missing));
    RevisionCheck.requireOneRow(dao.deleteLink(owner, t, commentId));
    RevisionCheck.requireOneRow(dao.deleteComment(commentId));
  }

  /**
   * The checks before a 132 write: the opening's view security, the write
   * fence, the owner belongs to the opening, and getSaveAllowed's locks.
   */
  void beginWrite(long openingId, CommentOwner owner, String type, UserContext user) {
    tombstone.requireViewable(openingId, user);
    if (ENFORCE_UPDATE_FENCE && !CommentOwner.PROJ.equals(owner.source())) {
      guard.assertCanUpdateOpening(openingId, user);
    }
    CommentHeader header = editorHeader(openingId, owner, type);
    if (CommentRules.stockingType(type) || statusLocked(header)) throw new BusinessRuleException(FORBIDDEN);
  }

  boolean statusLocked(CommentHeader header) {
    return CommentRules.statusLocked(header.status(), dao.lockedStatusDescriptions());
  }

  /** An SU / activity header must be of the URL's opening; otherwise it is "not found". */
  static CommentHeader ownedBy(long openingId, CommentHeader h, String pkg, String table) {
    if (!Long.toString(openingId).equals(h.openingId())) {
      throw new BusinessRuleException(invalid(pkg, table));
    }
    return h;
  }

  /** SELECT ... INTO: NO_DATA_FOUND is record.invalid, TOO_MANY_ROWS is record.toomany. */
  static CommentHeader one(List<CommentHeader> rows, String pkg, String tables) {
    if (rows.isEmpty()) throw new BusinessRuleException(invalid(pkg, tables));
    if (rows.size() > 1) {
      throw new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.toomany", pkg, "GET",
          tables, TOO_MANY_ROWS));
    }
    return rows.get(0);
  }

  static RuleViolation invalid(String pkg, String table) {
    return RuleViolation.error("results.web.usr.database.record.invalid", pkg, "GET", table);
  }

  static CommentHeader emptyHeader() {
    return new CommentHeader("", "", "", "", "", "", "", "", "", "", "", "", "", "");
  }
}
