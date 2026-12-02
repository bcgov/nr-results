package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.struct.v1.MeResponse;
import ca.bc.gov.nrs.results.api.util.JwtPrincipalUtil;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The current user's RESULTS context. Any authenticated RESULTS user may call it. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "User", description = "Current user context")
public class MeController {

  private final UserContextService userContextService;
  private final WebadeActions webadeActions;

  public MeController(UserContextService userContextService, WebadeActions webadeActions) {
    this.userContextService = userContextService;
    this.webadeActions = webadeActions;
  }

  @GetMapping(URL.ME)
  @Operation(summary = "The caller's roles and legacy user context")
  public MeResponse me() {
    UserContext ctx = userContextService.current();
    Map<String, Object> claims = RequestUtil.getCurrentJwt().getClaims();
    Object display = claims.get("display_name");
    return new MeResponse(
        ctx.userId(),
        display instanceof String s && !s.isBlank() ? s : RequestUtil.getCurrentUserName(),
        JwtPrincipalUtil.provider(claims),
        ctx.effectiveRole(),
        List.copyOf(RequestUtil.getCanonicalRoles()),
        ctx.ministry(),
        ctx.orgUnitNo(),
        ctx.orgLevel(),
        ctx.clientNumber(),
        RequestUtil.getClientNumbers(),
        webadeActions.actionsFor(RequestUtil.getCanonicalRoles()));
  }
}
