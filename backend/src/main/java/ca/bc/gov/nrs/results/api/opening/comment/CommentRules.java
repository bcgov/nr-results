package ca.bc.gov.nrs.results.api.opening.comment;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BiFunction;

/**
 * The legacy rules of the comment screens, one method per rule. Each returns
 * the violation (legacy key and arguments) or null.
 */
public final class CommentRules {

  static final String COMBINATION_LABEL = "Comment Source and Type Combination";
  static final int MAX_COMMENT = 2000;

  private CommentRules() {}

  /** Legacy {@code StringUtils.hasAValue}: not null and not "" (blanks count as a value). */
  static boolean hasAValue(String s) {
    return s != null && !s.isEmpty();
  }

  /**
   * RESULTS131 Go and Add New, {@code Results131CommentListForm.sourceTypeCombo}
   * (:49-81): when both source and type are entered, the combination must be
   * in SILV_COMMENT_XREF ({@code RESULTS_GET_CMT_TYPE_SRC_XREF} not blank).
   * "Invalid Comment Source and Type Combination."
   */
  static RuleViolation sourceTypeCombination(String source, String type,
      BiFunction<String, String, String> xref) {
    if (!hasAValue(source) || !hasAValue(type)) return null;
    return hasAValue(xref.apply(source, type)) ? null
        : RuleViolation.fieldError("type", "results.web.error.invalid.value", COMBINATION_LABEL);
  }

  /**
   * RESULTS131 Add New, {@code typeMandatory} (:84-95): a type must be
   * selected. "Comment Type is mandatory."
   */
  static RuleViolation typeMandatory(String type) {
    return hasAValue(type) ? null : RuleViolation.fieldError("type", "sil.error.usr.required", "Comment Type");
  }

  /**
   * RESULTS132 Save, {@code dataEntered} ({@code Results132CommentEditorForm.java:51-63}):
   * "Comment field cannot be blank."
   */
  static RuleViolation commentEntered(String text) {
    return hasAValue(text) ? null
        : RuleViolation.fieldError("commentText", "results.web.error.usr.cannot.be.blank", "Comment");
  }

  /**
   * RESULTS132 Save, {@code StringLengthValidator(2000)} (:70, :122-123):
   * "Comment may not exceed 2000 characters." Legacy counted characters, so a
   * text of 2000 characters but over 2000 UTF-8 bytes passed and then failed
   * on the VARCHAR2(2000 BYTE) column (ORA-12899, a system error); that case
   * gets the same message here (fix, like register U2).
   */
  static RuleViolation commentLength(String text) {
    if (text == null) return null;
    if (text.length() > MAX_COMMENT || text.getBytes(StandardCharsets.UTF_8).length > MAX_COMMENT) {
      return RuleViolation.fieldError("commentText", "results.web.error.invalid.length", "Comment",
          String.valueOf(MAX_COMMENT));
    }
    return null;
  }

  /**
   * Legacy getSaveAllowed (131 and 132), type part: comments of type STOCKING
   * are maintained elsewhere, so Add New / Save / Delete are disabled.
   */
  static boolean stockingType(String type) {
    return "STOCKING".equalsIgnoreCase(type == null ? "" : type);
  }

  /**
   * Legacy getSaveAllowed, status part: the header status (a description) is
   * the description of opening status RET or AMG
   * ({@code StringUtils.isStringEqual(status, desc, true, false, true)}: nulls as
   * "", case-sensitive, trimmed).
   */
  static boolean statusLocked(String headerStatus, List<String> lockedDescriptions) {
    String s = headerStatus == null ? "" : headerStatus.trim();
    for (String d : lockedDescriptions) {
      if (s.equals(d == null ? "" : d.trim())) return true;
    }
    return false;
  }

  /** The legacy operation whose required-key checks apply. */
  enum Op { GET, ADD, REMOVE }

  /**
   * The {@code required_value} checks of RESULTS_132_COMMENT_EDITOR GET / ADD /
   * REMOVE: the link table whose key is missing, or null. All report
   * {@code results.web.usr.database.missing:RESULTS_132_COMMENT_EDITOR,GET,<table>}
   * (ADD and REMOVE said GET too).
   */
  static String missingKeyTable(CommentOwner o, String type, Op op) {
    String src = o.source() == null ? "" : o.source();
    boolean milestone = CommentOwner.MILESTONE_TYPE.equals(type);
    switch (src) {
      case CommentOwner.SU -> {
        if (op == Op.GET) {
          // "type <> 'MILSTONE'" is NULL for a NULL type, so neither check fires then.
          if (type != null && !milestone && o.stockingStandardUnitId() == null) return "STOCKING_COMMENT_LINK";
          if (milestone && o.stockingStandardUnitId() == null) return "STOCKING_MILESTONE_CMT_LINK";
        } else {
          if (o.stockingStandardUnitId() == null) return "STOCKING_COMMENT_LINK";
          if (milestone && o.silvMilestoneType() == null) return "STOCKING_MILESTONE_CMT_LINK";
        }
        return null;
      }
      case CommentOwner.RSLT -> {
        return o.activityTreatmentUnitId() == null ? "ACTIVITY_TU_COMMENT_LINK" : null;
      }
      case CommentOwner.OPEN -> {
        return o.openingId() == null ? "OPENING_COMMENT_LINK" : null;
      }
      case CommentOwner.PROJ -> {
        // ADD had no PROJ check (an ADD without a project inserted nothing).
        return op != Op.ADD && o.silvicultureProjectId() == null ? "SILV_PROJECT_COMMENT_LINK" : null;
      }
      default -> {
        return null;
      }
    }
  }

  static RuleViolation missing(String table) {
    return RuleViolation.error("results.web.usr.database.missing", "RESULTS_132_COMMENT_EDITOR", "GET", table);
  }
}
