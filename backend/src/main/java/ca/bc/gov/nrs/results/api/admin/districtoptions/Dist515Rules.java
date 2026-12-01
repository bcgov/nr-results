package ca.bc.gov.nrs.results.api.admin.districtoptions;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.Objects;

/**
 * RESULTS515 rules ({@code Results515DistrictOptionsForm}, docs/legacy/screens.md AD515 and
 * docs/legacy/business-rules-java.md "515").
 */
final class Dist515Rules {

  static final String REQUIRED = "sil.error.usr.required";
  static final String KEY_CHANGED = "results.web.error.user.keychanged.generic";
  static final String BAD_EMAIL = "results.web.error.invalidEmailFormat";
  /** The characters {@code validateEmailFormat} refused ({@code StringUtils.containsNone}). */
  static final String BAD_EMAIL_CHARS = "!^%#$&*|{}:;/~`\"'";
  /** INBOX_NOTIFIER_EMAIL_ADDRESS VARCHAR2(100); the JSP allowed 128 (ORA-12899 in legacy). Fixed. */
  static final int EMAIL_MAX = 100;

  private Dist515Rules() {}

  /** Go: {@code searchOrgUnitRequired} - "District is mandatory.". */
  static RuleViolation searchRequired(Long searchOrgUnitNo) {
    return searchOrgUnitNo == null ? RuleViolation.fieldError("searchOrgUnitNo", REQUIRED, "District") : null;
  }

  /** Save: {@code orgUnitRequired} - a district must have been loaded. */
  static RuleViolation loadedRequired(Long orgUnitNo) {
    return orgUnitNo == null ? RuleViolation.fieldError("searchOrgUnitNo", REQUIRED, "District") : null;
  }

  /** Save: {@code searchKeyChanged} - the District select changed since Go. */
  static RuleViolation keyChanged(Long orgUnitNo, Long searchOrgUnitNo) {
    return orgUnitNo != null && !Objects.equals(orgUnitNo, searchOrgUnitNo)
        ? RuleViolation.fieldError("searchOrgUnitNo", KEY_CHANGED) : null;
  }

  /** Save: {@code validateEmailFormat} - not empty: exactly one "@" and none of {@link #BAD_EMAIL_CHARS}. */
  static RuleViolation emailFormat(String email) {
    if (email == null || email.isEmpty()) return null;
    long ats = email.chars().filter(c -> c == '@').count();
    boolean bad = email.chars().anyMatch(c -> BAD_EMAIL_CHARS.indexOf(c) >= 0);
    return ats != 1 || bad ? RuleViolation.fieldError("inboxNotifierEmail", BAD_EMAIL) : null;
  }

  /** Fix: the column holds 100 characters. */
  static RuleViolation emailLength(String email) {
    return email != null && email.length() > EMAIL_MAX
        ? RuleViolation.fieldError("inboxNotifierEmail", "sil.error.usr.field.char.length", "District Inbox Email",
            Integer.toString(EMAIL_MAX))
        : null;
  }

  /** The checkbox: "Y" when checked, else "N" (legacy {@code reset} set "N" for an unchecked box). */
  static String indicator(String v) {
    return "Y".equalsIgnoreCase(v) ? "Y" : "N";
  }
}
