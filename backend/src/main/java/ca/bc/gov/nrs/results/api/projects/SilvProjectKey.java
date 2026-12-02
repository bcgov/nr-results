package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;

/**
 * The Silviculture Project business key ("Project ID", e.g. {@code PL2004DCR0001}): base code (2), fiscal year (4),
 * org unit code (3) and the user-entered sequence (the rest, up to 4).
 *
 * <ul>
 *   <li>{@link #parse}: legacy {@code ProjectBeanKey} (fixed positions 0-2, 2-6, 6-9, 9-; a short key gives the
 *       partial pieces it has, the rest "").</li>
 *   <li>{@link #build}: {@code RESULTS_SILVICULTURE_PROJECT.build_project_id} (org code overload): the four parts
 *       concatenated, NULL unless all four are not NULL (docs/legacy/plsql-catalog.md "Project ID").</li>
 *   <li>{@link #validate}: legacy {@code ProjectIdValidator} (docs/legacy/screens.md P520 "Project Id").</li>
 * </ul>
 */
public record SilvProjectKey(String silvBaseCode, String fiscalYear, String orgUnitCode, String projectSequence) {

  /** Legacy {@code ProjectBeanKey(strKey)}. Null is all "". */
  public static SilvProjectKey parse(String key) {
    String base = "";
    String year = "";
    String org = "";
    String seq = "";
    if (key != null) {
      int n = key.length();
      if (n > 0) base = key.substring(0, Math.min(n, 2));
      if (n > 2) year = key.substring(2, Math.min(n, 6));
      if (n > 6) org = key.substring(6, Math.min(n, 9));
      if (n > 9) seq = key.substring(9);
    }
    return new SilvProjectKey(base, year, org, seq);
  }

  /** All four pieces present (the 520 search then ignores every other criterion). */
  public boolean complete() {
    return !silvBaseCode.isEmpty() && !fiscalYear.isEmpty() && !orgUnitCode.isEmpty() && !projectSequence.isEmpty();
  }

  /** {@code build_project_id(base, fiscal_year, org_unit_code, seq)}: null unless all four are not null. */
  public static String build(String base, Object fiscalYear, String orgUnitCode, String sequence) {
    if (base == null || fiscalYear == null || orgUnitCode == null || sequence == null) return null;
    String y = fiscalYear instanceof java.math.BigDecimal b ? b.toPlainString() : fiscalYear.toString();
    return base + y + orgUnitCode + sequence;
  }

  /**
   * {@code ProjectIdValidator.validate()} (results/data/validators/ProjectIdValidator.java). With
   * {@code allFieldsRequired} (RESULTS525 Go) a missing piece is {@code invalidProjectId}; then, piece by piece,
   * a short piece is {@code partialProjectId} and a wrong character class is the typed message with the piece name.
   */
  public static RuleViolation validate(String field, String value, String label, boolean allFieldsRequired) {
    SilvProjectKey k = parse(value);
    if (allFieldsRequired && (k.fiscalYear.isEmpty() || k.orgUnitCode.isEmpty() || k.projectSequence.isEmpty()
        || k.silvBaseCode.isEmpty())) {
      return RuleViolation.fieldError(field, "results.web.error.usr.field.invalidProjectId");
    }
    if (!k.silvBaseCode.isEmpty()) {
      if (k.silvBaseCode.length() < 2) {
        return RuleViolation.fieldError(field, "results.web.error.usr.field.partialProjectId", label);
      }
      if (!alpha(k.silvBaseCode)) {
        return RuleViolation.fieldError(field, "results.web.error.usr.char.type", label + " (Base Code)");
      }
    }
    if (!k.fiscalYear.isEmpty()) {
      if (k.fiscalYear.length() < 4) {
        return RuleViolation.fieldError(field, "results.web.error.usr.field.partialProjectId", label);
      }
      if (!numeric(k.fiscalYear)) {
        return RuleViolation.fieldError(field, "sil.error.usr.numeric.type", label + " (Year)");
      }
    }
    if (!k.orgUnitCode.isEmpty()) {
      if (k.orgUnitCode.length() < 3) {
        return RuleViolation.fieldError(field, "results.web.error.usr.field.partialProjectId", label);
      }
      if (!alpha(k.orgUnitCode)) {
        return RuleViolation.fieldError(field, "results.web.error.usr.char.type", label + " (Org Unit)");
      }
    }
    if (!k.projectSequence.isEmpty()) {
      for (int i = 0; i < k.projectSequence.length(); i++) {
        if (!Character.isLetterOrDigit(k.projectSequence.charAt(i))) {
          return RuleViolation.fieldError(field, "sil.error.usr.field.notAlphaNumeric", label + " (Sequence)");
        }
      }
    }
    return null;
  }

  /** {@code Integer.parseInt} succeeds (a sign is accepted, as legacy). */
  static boolean numeric(String s) {
    try {
      Integer.parseInt(s);
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  static boolean alpha(String s) {
    for (int i = 0; i < s.length(); i++) {
      if (!Character.isLetter(s.charAt(i))) return false;
    }
    return true;
  }
}
