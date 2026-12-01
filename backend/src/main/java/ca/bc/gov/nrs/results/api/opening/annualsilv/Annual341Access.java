package ca.bc.gov.nrs.results.api.opening.annualsilv;

import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import org.springframework.stereotype.Component;

/** The caller's legacy authorities RESULTS341 consults ({@code ResultsUser.canPerformAction / getIsSystemAdmin}). */
@Component
public class Annual341Access {

  private final WebadeActions webade;

  public Annual341Access(WebadeActions webade) {
    this.webade = webade;
  }

  public boolean systemAdmin() {
    return RequestUtil.getCanonicalRoles().contains(ResultsRoles.SYSTEM_ADMIN);
  }

  public boolean can(String action) {
    return webade.can(action);
  }
}
