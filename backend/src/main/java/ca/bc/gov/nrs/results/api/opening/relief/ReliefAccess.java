package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The caller's roles and WebADE actions as {@code Results108FRPAAppForm} tested them (form :970-1080). Legacy
 * {@code ResultsUser.getIsSystemAdmin/getIsApproval/getIsDeclaration/getIsPreview} are "holds exactly that role"
 * (not the hierarchy), so PREVIEW does not imply DECLARATION here.
 */
@Component
public class ReliefAccess {

  /** The 108 screen action; buttons are {@code SCREEN + "/" + label}. */
  public static final String SCREEN = "RESULTS108FRPAAPPACTION";
  public static final String APPROVE = SCREEN + "/Approve";
  public static final String NOT_APPROVE = SCREEN + "/Not Approve";
  /** Save, Submit and Delete checked the 325 Milestones Save action (register S5, kept). */
  public static final String MILESTONES_SAVE = "RESULTS325MILESTONESACTION/Save";

  private final WebadeActions webade;

  public ReliefAccess(WebadeActions webade) {
    this.webade = webade;
  }

  /** The caller's canonical roles. */
  protected Set<String> roles() {
    return RequestUtil.getCanonicalRoles();
  }

  /** {@code canPerformAction(action)}. */
  public boolean can(String action) {
    return webade.canPerform(roles(), action);
  }

  /**
   * The role part of {@code getSaveIsEnabled} / {@code getSaveActivityIsEnabled}: SYSTEM_ADMIN, APPROVAL or
   * DECLARATION, and {@code getSaveEnabled(..., "RESULTS325MILESTONESACTION/Save")} step 1. Opening security (step 3)
   * is the tombstone's {@code editEnabled}.
   */
  public boolean mayMaintain() {
    Set<String> r = roles();
    boolean role = r.contains(ResultsRoles.SYSTEM_ADMIN) || r.contains(ResultsRoles.APPROVAL)
        || r.contains(ResultsRoles.DECLARATION);
    return role && webade.canPerform(r, MILESTONES_SAVE);
  }

  /** {@code getApproveIsEnabled}. */
  public boolean mayApprove() {
    return can(APPROVE);
  }

  /** {@code getRejectIsEnabled}. */
  public boolean mayNotApprove() {
    return can(NOT_APPROVE);
  }

  /** {@code getResultsUser().getIsPreview()}. */
  public boolean isPreview() {
    return roles().contains(ResultsRoles.PREVIEW);
  }
}
