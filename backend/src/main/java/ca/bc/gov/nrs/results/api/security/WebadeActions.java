package ca.bc.gov.nrs.results.api.security;

import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Legacy WebADE action authorization: {@code user.canPerformAction(action)}.
 *
 * <p>Legacy RESULTS gated every screen entry and every button through the
 * {@code ACTION_LNK} table (role → action), not through the role ranking. The
 * grants mostly follow the ranking but not exactly (docs/legacy/screens.md §2,
 * Appendix C), so to behave identically we check the same grants, ported to
 * {@code security/webade-action-grants.csv}.
 *
 * <p>WebADE grants are a union over every role the user actually holds (no
 * implied roles). Action names take the legacy forms
 * {@code RESULTS301OPENINGINQUIRYACTION} (screen entry),
 * {@code RESULTS301OPENINGINQUIRYACTION/Save} (button) or
 * {@code RESULTS_505_STDS_PROPOSAL.SUBMIT} (DB action).
 *
 * <p>Use from method security as {@code @PreAuthorize("@webade.can('…')")}.
 */
@Component("webade")
public class WebadeActions {

  static final String RESOURCE = "security/webade-action-grants.csv";

  private final Map<String, Set<String>> grantsByRole;

  public WebadeActions() {
    this(load());
  }

  WebadeActions(Map<String, Set<String>> grantsByRole) {
    this.grantsByRole = grantsByRole;
  }

  /** True when the current caller holds a role granted {@code action}. */
  public boolean can(String action) {
    return canPerform(RequestUtil.getCanonicalRoles(), action);
  }

  /** True when any of {@code roles} is granted {@code action}. */
  public boolean canPerform(Collection<String> roles, String action) {
    if (roles == null || action == null) return false;
    for (String role : roles) {
      Set<String> grants = grantsByRole.get(role);
      if (grants != null && grants.contains(action)) return true;
    }
    return false;
  }

  /** Every action any of {@code roles} is granted, sorted. */
  public java.util.List<String> actionsFor(Collection<String> roles) {
    java.util.TreeSet<String> out = new java.util.TreeSet<>();
    for (String role : roles) {
      Set<String> grants = grantsByRole.get(role);
      if (grants != null) out.addAll(grants);
    }
    return java.util.List.copyOf(out);
  }

  /** Number of grants loaded per role (for diagnostics and tests). */
  public Map<String, Integer> grantCounts() {
    Map<String, Integer> out = new HashMap<>();
    grantsByRole.forEach((r, a) -> out.put(r, a.size()));
    return out;
  }

  private static Map<String, Set<String>> load() {
    Map<String, Set<String>> map = new HashMap<>();
    try (BufferedReader in = new BufferedReader(new InputStreamReader(
        new ClassPathResource(RESOURCE).getInputStream(), StandardCharsets.UTF_8))) {
      String line;
      while ((line = in.readLine()) != null) {
        if (line.isBlank() || line.startsWith("#")) continue;
        int comma = line.indexOf(',');
        if (comma < 0) continue;
        map.computeIfAbsent(line.substring(0, comma), k -> new HashSet<>())
            .add(line.substring(comma + 1));
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot load " + RESOURCE, e);
    }
    map.replaceAll((k, v) -> Set.copyOf(v));
    return Map.copyOf(map);
  }
}
