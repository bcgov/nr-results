package ca.bc.gov.nrs.results.api.inbox;

import java.util.Set;
import java.util.function.Predicate;

/**
 * The RESULTS201 per-row button rules, line for line from {@code biz/Results201FieldManager} (visibility),
 * {@code biz/Results201ButtonManager.getAcceptIsEnabled} and {@code Results201InboxSrchForm.get*IsEnabled}
 * (enablement = the WebADE check {@code RESULTS201INBOXSRCHACTION/<Button>}; the opening-security part of
 * {@code getSaveEnabled} always passed because the inbox has no opening context), plus the JSP's own
 * conditions (docs/legacy/screens.md "RESULTS201 Inbox Search", Buttons / actions;
 * docs/legacy/business-rules-java.md §3.7).
 *
 * <p>The same rules are re-checked on the server for every action (see {@link Inbox201ActionService}).
 */
public final class Inbox201ButtonRules {

  public static final String SCREEN = "RESULTS201INBOXSRCHACTION";

  static final Set<String> SUB_OR_AMG = Set.of("SUB", "AMG");

  private Inbox201ButtonRules() {}

  /**
   * The caller as the form saw it.
   *
   * @param can          WebADE check of {@code RESULTS201INBOXSRCHACTION/<button>}
   * @param systemAdmin  {@code getIsSystemAdmin()}
   * @param preview      {@code getIsPreview()} (holds RESULTS_PREVIEW)
   * @param userOrgUnit  {@code getUser_org_unit()} (the selected org unit), "" if none
   * @param orgUnits     {@code getOrgUnits()}: the user's org units (here the selected one)
   * @param bulkMode     {@code p_preapproved_ind = 'Y'} ({@code getBulkApproveIsVisible})
   */
  public record Caller(Predicate<String> can, boolean systemAdmin, boolean preview, String userOrgUnit,
      Set<String> orgUnits, boolean bulkMode) {

    boolean can(String button) {
      return can.test(SCREEN + "/" + button);
    }
  }

  /** All flags for one row. */
  public static Inbox201RowActions actions(Inbox201Row r, Caller c) {
    String type = nz(r.inboxType());
    String status = nz(r.status());
    boolean approveEnabled = c.can("Approve");
    return new Inbox201RowActions(
        submitVisible(type, status), c.can("Submit"),
        acceptVisible(type, status), acceptEnabled(c, r.adminDistrictNo()) && c.can("Accept"),
        // The JSP rendered the row Approve only for Amendment and Standards rows.
        approveVisible(approveEnabled, status) && (Inbox201Row.AMENDMENT.equals(type)
            || Inbox201Row.STANDARDS.equals(type)), approveEnabled,
        preApproveVisible(c, approveEnabled, r.adminDistrictNo(), status, r.ripId()), c.can("Pre-Approve"),
        notApproveVisible(status), c.can("Not Approve"),
        deleteVisible(type, status), c.can("Delete"),
        checkboxApproveVisible(c.bulkMode(), status), c.can("Approve Selected"),
        c.can("Details"), c.can("History"));
  }

  /** {@code getSubmitIsVisible}: Amendment + AMD, or Standards + DFT. */
  static boolean submitVisible(String type, String status) {
    return (Inbox201Row.AMENDMENT.equals(type) && "AMD".equals(status))
        || (Inbox201Row.STANDARDS.equals(type) && "DFT".equals(status));
  }

  /** {@code getAcceptIsVisible}: Opening + DFT. */
  static boolean acceptVisible(String type, String status) {
    return Inbox201Row.OPENING.equals(type) && "DFT".equals(status);
  }

  /** {@code Results201ButtonManager.getAcceptIsEnabled}: system admin, or the user's org unit is the row's district. */
  static boolean acceptEnabled(Caller c, String recordAdminDistrictNo) {
    if (c.systemAdmin()) return true;
    return c.userOrgUnit() != null && c.userOrgUnit().equalsIgnoreCase(nz(recordAdminDistrictNo));
  }

  /** {@code getApproveIsVisible}: SUB or AMG, and Approve enabled. */
  static boolean approveVisible(boolean approveEnabled, String status) {
    return SUB_OR_AMG.contains(status) && approveEnabled;
  }

  /** {@code getDeleteIsVisible}: Opening + DFT. */
  static boolean deleteVisible(String type, String status) {
    return Inbox201Row.OPENING.equals(type) && "DFT".equals(status);
  }

  /** {@code getNotApproveIsVisible}: SUB or AMG. */
  static boolean notApproveVisible(String status) {
    return SUB_OR_AMG.contains(status);
  }

  /**
   * {@code getPreApprovedIsVisible}: a previewer who cannot approve, the row's district among the user's org
   * units, not yet pre-approved (blank rip id), status SUB or AMG.
   */
  static boolean preApproveVisible(Caller c, boolean approveEnabled, String orgUnit, String status, String ripId) {
    if (!c.preview()) return false;
    if (approveEnabled) return false;
    if (orgUnit == null || !c.orgUnits().contains(orgUnit)) return false;
    if (ripId != null && !ripId.isBlank()) return false;
    return SUB_OR_AMG.contains(status);
  }

  /** {@code getCheckboxApproveIsVisible}: bulk mode and SUB or AMG. */
  static boolean checkboxApproveVisible(boolean bulkMode, String status) {
    return bulkMode && SUB_OR_AMG.contains(status);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
