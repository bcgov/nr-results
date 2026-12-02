package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import org.springframework.stereotype.Component;

/** The caller's legacy authorities RESULTS210 consults ({@code ResultsUser}), from the request's roles. */
@Component
public class Amg210Access {

  public static final String ENTRY = "RESULTS210AMGAPPACTION";
  public static final String APPROVE = "RESULTS210AMGAPPACTION/Approve";
  public static final String NOT_APPROVE = "RESULTS210AMGAPPACTION/Not Approve";
  public static final String PRE_APPROVE = "RESULTS210AMGAPPACTION/Pre-Approve";
  /** The inbox's row / bulk Approve, which reaches {@link Amg210Service} through the approver contract. */
  public static final String INBOX_APPROVE = "RESULTS201INBOXSRCHACTION/Approve";

  private final WebadeActions webade;

  public Amg210Access(WebadeActions webade) {
    this.webade = webade;
  }

  /** {@code hasAuthority(ResultsUser.systemAdmin)}. */
  public boolean systemAdmin() {
    return RequestUtil.getCanonicalRoles().contains(ResultsRoles.SYSTEM_ADMIN);
  }

  /** {@code ResultsUser.getIsPreview()}: holds RESULTS_PREVIEW. */
  public boolean preview() {
    return RequestUtil.getCanonicalRoles().contains(ResultsRoles.PREVIEW);
  }

  /** {@code canPerformAction(action)}. */
  public boolean can(String action) {
    return webade.can(action);
  }
}
