package ca.bc.gov.nrs.results.api.opening.milestone;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * One failure of {@code RESULTS_MILESTONES.DECLARE_EDITS} (docs/legacy/plsql-catalog.md §2.8
 * "DECLARE_EDITS"). Legacy produced either an online message key ({@code p_submission_ind <> 'Y'}) or an ESF
 * XML error ({@code RESULTS_XML_ERRORS.INSERT_XML_ERRORS2(ref, value)}); the caller picks the form with
 * {@link #online()} or {@link #esfRef()} / {@link #esfValue()}.
 *
 * @param kind            which rule failed
 * @param standardsUnitId the SU's {@code standards_unit_id} (submitted value first), for the ESF text; may be null
 * @param type            the milestone type
 * @param declaredDate    the declared date tested (FG rule)
 * @param dueEarlyDate    the FG {@code due_early_date} it was compared with (FG rule)
 */
public record DeclareEdit(
    Kind kind, String standardsUnitId, String type, LocalDateTime declaredDate, LocalDateTime dueEarlyDate) {

  public enum Kind {
    /** Rule 1: FG declared before its early due date. */
    FG_BEFORE_DUE,
    /** Rule 2: FG / NR declared without forest cover. */
    NO_FOREST_COVER
  }

  private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("uuuu-MM-dd");

  /**
   * The online message: {@code results.web.usr.database.record.FGDeclDue} or
   * {@code results.web.usr.database.decl.fg.nr.fc:<type>}.
   */
  public RuleViolation online() {
    return kind == Kind.FG_BEFORE_DUE
        ? RuleViolation.error("results.web.usr.database.record.FGDeclDue")
        : RuleViolation.error("results.web.usr.database.decl.fg.nr.fc", type);
  }

  /** The ESF error reference: 246 (FG before due) or 273 (no forest cover). */
  public int esfRef() {
    return kind == Kind.FG_BEFORE_DUE ? 246 : 273;
  }

  /** The ESF error value text, exactly as legacy concatenated it (NULL pieces are empty). */
  public String esfValue() {
    String su = standardsUnitId == null ? "" : standardsUnitId;
    if (kind == Kind.FG_BEFORE_DUE) {
      return " Value: SU " + su + " FG Declared Date=" + format(declaredDate) + " Due date=" + format(dueEarlyDate);
    }
    return " Value: SU " + su + " Milestone Type " + (type == null ? "" : type);
  }

  private static String format(LocalDateTime d) {
    return d == null ? "" : d.format(YMD);
  }
}
