package ca.bc.gov.nrs.results.api.struct.v1;

import java.util.List;

/**
 * The caller as the SPA needs it: identity, the legacy role model, and the
 * legacy user context (ministry vs licensee, org unit, active client).
 *
 * @param userId          audit user id, e.g. {@code IDIR\JSMITH}
 * @param displayName     token {@code display_name}, else the username
 * @param identityProvider {@code IDIR} or {@code BCEID}
 * @param effectiveRole   highest main role (legacy usersRoleName), may be null
 * @param roles           every canonical RESULTS role held, scope suffixes removed
 * @param ministry        legacy isMinistryUser
 * @param orgUnitNo       user's ORG_UNIT_NO, or null
 * @param orgLevel        D / R / H / T, or ""
 * @param clientNumber    active forest client, or ""
 * @param clientNumbers   every client the user holds a grant for (org picker)
 * @param actions         legacy WebADE actions the user may perform (screen entry / button), sorted
 */
public record MeResponse(
    String userId,
    String displayName,
    String identityProvider,
    String effectiveRole,
    List<String> roles,
    boolean ministry,
    Long orgUnitNo,
    String orgLevel,
    String clientNumber,
    List<String> clientNumbers,
    List<String> actions) {}
