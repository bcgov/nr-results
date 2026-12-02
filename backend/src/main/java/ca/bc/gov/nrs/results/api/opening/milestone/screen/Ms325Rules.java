package ca.bc.gov.nrs.results.api.opening.milestone.screen;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * RESULTS325 button rules ({@code Results325ButtonManager}, {@code Results325MilestonesForm.getSaveDisabled /
 * getUndeclareIsEnabled / getDeclaredDateCalendarDisabled}) and Save validators ({@code Results325MilestonesForm}
 * lines 146-217). Spec: docs/legacy/business-rules-java.md "Milestones (325)" and "3.4 Milestone declarations".
 */
public final class Ms325Rules {

  /** Comment limit of the 325 Save validator ({@code commentValidation}). */
  public static final int MAX_COMMENT = 2000;
  /** Undeclare note limit ({@code getUndeclareReason.jsp}). */
  public static final int MAX_UNDECLARE_NOTE = 1980;

  public static final String DECLARED_DATE = "declaredDate";
  /** Legacy label of the DateValidator, trailing space included ("Declared Date  is mandatory."). */
  static final String DECLARED_DATE_LABEL = "Declared Date ";
  public static final String OWNERSHIP = "results.web.error.user.declared_date.declared";

  private Ms325Rules() {}

  /** The legacy role flags ({@code ResultsUser.getIsSystemAdmin / getIsApproval / getIsDeclaration}): exact roles held. */
  public record Roles(boolean systemAdmin, boolean approval, boolean declaration) {

    public static Roles of(Set<String> canonicalRoles) {
      Set<String> r = canonicalRoles == null ? Set.of() : canonicalRoles;
      return new Roles(r.contains(ResultsRoles.SYSTEM_ADMIN), r.contains(ResultsRoles.APPROVAL),
          r.contains(ResultsRoles.DECLARATION));
    }

    /** "must have correct level of privilege": System Admin, Approval or Declaration. */
    public boolean mayDeclare() {
      return systemAdmin || approval || declaration;
    }
  }

  static boolean retOrAmg(String status) {
    return "RET".equalsIgnoreCase(trim(status)) || "AMG".equalsIgnoreCase(trim(status));
  }

  /** {@code MILESTONES_CAN_BE_DECLARED} / the buttons' "status of APP or FG". */
  public static boolean declarable(String status) {
    return "APP".equalsIgnoreCase(trim(status)) || "FG".equalsIgnoreCase(trim(status));
  }

  /**
   * {@code getSaveDisabled} without the "no row selected" part: RET / AMG, or no
   * {@code RESULTS325MILESTONESACTION/Save} with opening security ({@code saveEnabled}).
   */
  public static boolean saveAllowed(String status, boolean saveEnabled) {
    return !retOrAmg(status) && saveEnabled;
  }

  /** {@code getDeclaredDateCalendarDisabled}: the opening is RET. */
  public static boolean declaredDateDisabled(String status) {
    return "RET".equalsIgnoreCase(trim(status));
  }

  /**
   * {@code getUpdateIsEnabled(existInd, milestoneType)}: not RET / AMG; FG / NR need forest cover; status APP
   * or FG; System Admin, Approval or Declaration; {@code getSaveEnabled("Save")}. Also off for an SU row without
   * a milestone (no type), which legacy left enabled although its Save could only fail "record modified".
   */
  public static boolean updateEnabled(String status, String existInd, String type, Roles roles, boolean saveEnabled) {
    if (retOrAmg(status)) return false;
    if (type == null || type.isEmpty()) return false;
    if ("N".equals(existInd) && ("FG".equalsIgnoreCase(type) || "NR".equalsIgnoreCase(type))) return false;
    if (!declarable(status)) return false;
    if (!roles.mayDeclare()) return false;
    return saveEnabled;
  }

  /**
   * {@code getUndeclareIsEnabled(declaredUserId)}: not RET / AMG; status APP or FG; declared; the Declaration
   * ownership rule; System Admin, Approval or Declaration; {@code getSaveEnabled("Save")}.
   */
  public static boolean undeclareEnabled(String status, String declaredUserid, Roles roles, String userId,
      String openingClient, String userClient, boolean saveEnabled) {
    if (retOrAmg(status)) return false;
    if (!declarable(status)) return false;
    if (declaredUserid == null || declaredUserid.isEmpty()) return false;
    if (notOwner(roles, declaredUserid, userId, openingClient, userClient)) return false;
    if (!roles.mayDeclare()) return false;
    return saveEnabled;
  }

  /**
   * The Declaration-user ownership rule ({@code declaredDateUserCheck}, {@code getUndeclareIsEnabled}): a
   * Declaration user who is not the declared user, when both the opening's and the user's clients are set and
   * differ (case-insensitive). Not applied to an undeclared row.
   */
  public static boolean notOwner(Roles roles, String declaredUserid, String userId, String openingClient,
      String userClient) {
    return roles.declaration()
        && declaredUserid != null && !declaredUserid.isEmpty()
        && !declaredUserid.equalsIgnoreCase(userId)
        && !isBlank(openingClient) && !isBlank(userClient)
        && !openingClient.equalsIgnoreCase(userClient);
  }

  /**
   * The 325 Save validators, in legacy order: Declared Date required and format; &lt;= today; the ownership rule
   * (with the row's current declared user); year 1900-2050; each comment &lt;= 2000 characters.
   */
  public static Violations validateSave(String declaredDate, LocalDate today, Roles roles, String rowDeclaredUserid,
      String userId, String openingClient, String userClient, List<String> commentTexts) {
    Violations v = new Violations();
    v.add(LegacyValidators.date(DECLARED_DATE, declaredDate, "sil.error.usr.date.format.general", DECLARED_DATE_LABEL,
        "YYYY-MM-DD", true));
    v.add(notAfterToday(declaredDate, today));
    if (notOwner(roles, rowDeclaredUserid, userId, openingClient, userClient)) {
      v.add(RuleViolation.fieldError(DECLARED_DATE, OWNERSHIP));
    }
    v.add(yearRange(declaredDate));
    for (int i = 0; i < commentTexts.size(); i++) {
      v.add(commentLength("comments[" + i + "].commentText", commentTexts.get(i)));
    }
    return v;
  }

  /**
   * {@code declaredDateLessThanCurrentDate}: a parsable date after today (server date) is "Declared Date must be
   * less than or equal to Today's Date."; blank or unparsable passes (the DateValidator reports it).
   */
  static RuleViolation notAfterToday(String declaredDate, LocalDate today) {
    if (declaredDate == null || declaredDate.isEmpty()) return null;
    LocalDate d = LegacyValidators.parse(declaredDate);
    if (d == null || !d.isAfter(today)) return null;
    return RuleViolation.fieldError(DECLARED_DATE, "sil.error.usr.field.lessthanequal", "Declared Date",
        "Today's Date");
  }

  /** {@code ResultsDateYearValidator("Declared Date Year")}: length &gt;= 10 and year outside 1900-2050. */
  static RuleViolation yearRange(String declaredDate) {
    if (declaredDate == null || declaredDate.length() < 10) return null;
    try {
      int year = Integer.parseInt(declaredDate.substring(0, 4));
      if (year < 1900 || year > 2050) {
        return RuleViolation.fieldError(DECLARED_DATE, "sil.error.usr.field.range", "Declared Date Year", "1900",
            "2050");
      }
    } catch (NumberFormatException e) {
      // reported by the date validator
    }
    return null;
  }

  /**
   * {@code commentValidation}: "Comment cannot exceed 2000 characters." Legacy checked only the selected
   * milestone's first comment; every saved comment is checked here, also in UTF-8 bytes (the column is
   * VARCHAR2(2000 BYTE), so a longer text failed with an Oracle error).
   */
  static RuleViolation commentLength(String field, String text) {
    if (text == null) return null;
    if (text.length() > MAX_COMMENT || text.getBytes(StandardCharsets.UTF_8).length > MAX_COMMENT) {
      return RuleViolation.fieldError(field, "sil.error.usr.field.char.length", "Comment", String.valueOf(MAX_COMMENT));
    }
    return null;
  }

  /**
   * The undeclare note: required (legacy alert "Undeclare note is a required field. Please enter a note";
   * whitespace only was not submitted) and at most 1980 characters (legacy offered to truncate in the popup).
   * The stored comment "UNDECLARE: note" must also fit 2000 bytes.
   */
  public static RuleViolation undeclareNote(String note) {
    if (note == null || note.isBlank()) {
      return RuleViolation.fieldError("undeclareReason", "results.error.milestone.undeclare.note.required");
    }
    if (note.length() > MAX_UNDECLARE_NOTE
        || ("UNDECLARE: " + note).getBytes(StandardCharsets.UTF_8).length > MAX_COMMENT) {
      return RuleViolation.fieldError("undeclareReason", "results.error.milestone.undeclare.note.length",
          String.valueOf(MAX_UNDECLARE_NOTE));
    }
    return null;
  }

  private static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }
}
