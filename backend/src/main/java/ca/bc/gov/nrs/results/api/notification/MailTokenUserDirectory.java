package ca.bc.gov.nrs.results.api.notification;

import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * {@link MailUserDirectory} from the caller's access token: the signed-in user's {@code email} and
 * {@code display_name} claims (BC Gov SSO, scope {@code email}). Any other user id is not found.
 */
@Component
public class MailTokenUserDirectory implements MailUserDirectory {

  @Override
  public Optional<MailRecipient> find(String userId) {
    if (userId == null || userId.isBlank()) return Optional.empty();
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) return Optional.empty();
    if (!userId.equalsIgnoreCase(RequestUtil.getCurrentAuditUserId())) return Optional.empty();
    Map<String, Object> claims = jwt.getClaims();
    String display = text(claims.get("display_name"));
    if (display.isBlank()) display = text(claims.get("name"));
    if (display.isBlank()) display = userId;
    return Optional.of(new MailRecipient(text(claims.get("email")), display));
  }

  private static String text(Object o) {
    return o instanceof String s ? s.trim() : "";
  }
}
