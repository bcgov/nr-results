import {
  AVAILABLE_ROLES,
  PROJECT_ROLES,
  ROLE_HIERARCHY,
  type FamLoginUser,
  type IdpProviderType,
  type ROLE_TYPE,
  type USER_PRIVILEGE_TYPE,
} from './types';

/**
 * The claims RESULTS reads off a BC Gov SSO access token.
 *
 * Names follow the SSO identity-mappers reference for the *IDIR - MFA* and
 * *BCeID Business* integrations:
 * https://bcgov.github.io/sso-docs/advanced/identity-mappers
 *
 * All of these ride the access token (a CSS console setting per environment).
 */
export type KeycloakProfile = {
  /** `<guid>@azureidir` / `<guid>@bceidbusiness`. Stable per user per provider. */
  preferred_username?: string;
  idir_username?: string;
  idir_user_guid?: string;
  bceid_username?: string;
  bceid_user_guid?: string;
  bceid_business_name?: string;
  /** `azureidir` for IDIR - MFA, `bceidbusiness` for BCeID Business. */
  identity_provider?: string;
  display_name?: string;
  given_name?: string;
  family_name?: string;
  email?: string;
  name?: string;
  /** Roles CSS attaches for the client the token was issued to. */
  client_roles?: string[];
  resource_access?: Record<string, { roles?: string[] }>;
  azp?: string;
  [claim: string]: unknown;
};

/**
 * FAM's own bookkeeping roles, which reach the token like any other role —
 * e.g. `FAM:EXPIRES:2026-09-30:RESULTS_UPDATE_FOREST_CLIENT-00012345`. They
 * must never be read as privileges.
 */
const FAM_SIDECAR_PREFIX = 'FAM:';

/**
 * Normalises the realm's provider alias to the name RESULTS uses.
 *
 * IDIR - MFA reports `azureidir`; the legacy alias is `idir`. BCeID Business
 * reports `bceidbusiness`. Falls back to the `preferred_username` suffix, which
 * is always present. Anything else is left undefined rather than guessed at.
 */
export const parseIdpProvider = (profile: KeycloakProfile): IdpProviderType | undefined => {
  const raw = (
    profile.identity_provider ??
    profile.preferred_username?.split('@')[1] ??
    ''
  ).toLowerCase();
  if (raw === 'azureidir' || raw === 'idir') return 'IDIR';
  if (raw === 'bceidbusiness' || raw === 'bceidboth') return 'BCEIDBUSINESS';
  return undefined;
};

/**
 * The caller's roles for the client the token was issued to, minus FAM's
 * `FAM:` sidecars.
 *
 * Under CSS these arrive as `client_roles`. Falls back to
 * `resource_access.<azp>.roles`, which is where stock Keycloak puts them —
 * which one appears depends on the realm's mappers, so both are read.
 */
export const extractRoles = (profile: KeycloakProfile | undefined): string[] => {
  if (!profile) return [];
  let roles: string[] = [];
  if (Array.isArray(profile.client_roles) && profile.client_roles.length > 0) {
    roles = profile.client_roles;
  } else if (profile.azp) {
    const fromResourceAccess = profile.resource_access?.[profile.azp]?.roles;
    roles = Array.isArray(fromResourceAccess) ? fromResourceAccess : [];
  }
  return roles.filter((role) => typeof role === 'string' && !role.startsWith(FAM_SIDECAR_PREFIX));
};

/** Scope types FAM appends to a role name, longest first. */
const SCOPE_TYPES = ['FOREST_CLIENT', 'DISTRICT', 'REGION'] as const;

/**
 * Splits a FAM role name into its base role and scopes — FAM's own grammar
 * (`CssRoleNaming.parse` in nr-fam), mirrored by the backend's FamRoles.parse:
 *
 *   RESULTS_UPDATE_FOREST_CLIENT-00012345 → RESULTS_UPDATE, {FOREST_CLIENT: 00012345}
 *   RESULTS_APPROVAL_DISTRICT-DCK         → RESULTS_APPROVAL, {DISTRICT: DCK}
 *
 * Peels suffixes from the right: the value is everything after the last `-`,
 * and what precedes it must end in a known `_<SCOPE_TYPE>`. Never splits on
 * underscores — `FOREST_CLIENT` and region values contain them.
 */
export function parseFamRole(roleName: string): { base: string; scopes: Record<string, string> } {
  const scopes: Record<string, string> = {};
  let remaining = roleName;
  for (;;) {
    const hyphen = remaining.lastIndexOf('-');
    if (hyphen < 0) break;
    const head = remaining.slice(0, hyphen);
    const value = remaining.slice(hyphen + 1);
    const type = SCOPE_TYPES.find((t) => head.endsWith(`_${t}`) && head.length > t.length + 1);
    if (!type) break;
    scopes[type] = value;
    remaining = head.slice(0, head.length - type.length - 1);
  }
  return { base: remaining, scopes };
}

// ── Token parsing ────────────────────────────────────────────────────

/** Canonical RESULTS role for a FAM role name (exact base match), mirroring ResultsRoles.canonicalRoleFor. */
function canonicalRoleFor(roleName: string): ROLE_TYPE | undefined {
  const { base } = parseFamRole(roleName);
  return (AVAILABLE_ROLES as readonly string[]).includes(base) ? (base as ROLE_TYPE) : undefined;
}

/** Highest main role among those held (legacy usersRoleName), or undefined. */
export function highestRole(roles: ROLE_TYPE[]): (typeof ROLE_HIERARCHY)[number] | undefined {
  return ROLE_HIERARCHY.find((role) => roles.includes(role));
}

/**
 * Capability roles for a set of held roles: the highest main role plus every
 * main role below it, plus any project roles. Mirrors the backend
 * ResultsAuthoritiesConverter, so the UI gates exactly as the API does.
 */
export function capabilityRoles(held: ROLE_TYPE[]): ROLE_TYPE[] {
  const out: ROLE_TYPE[] = [];
  const top = highestRole(held);
  if (top) out.push(...ROLE_HIERARCHY.slice(ROLE_HIERARCHY.indexOf(top)));
  for (const p of PROJECT_ROLES) if (held.includes(p)) out.push(p);
  return out;
}

/** Legacy ResultsUser.hasAuthority(role) for a user. */
export function hasAuthority(user: FamLoginUser | undefined, role: ROLE_TYPE): boolean {
  return !!user?.roles?.includes(role);
}

/** Parses access-token claims into the RESULTS user shape. */
export const parseToken = (profile: KeycloakProfile | undefined): FamLoginUser | undefined => {
  if (!profile) return undefined;
  const idpProvider = parseIdpProvider(profile);
  const userName = profile.idir_username ?? profile.bceid_username ?? '';
  const firstName = profile.given_name ?? '';
  const lastName = profile.family_name ?? '';
  const displayName =
    profile.display_name ?? profile.name ?? [firstName, lastName].filter(Boolean).join(' ');
  const privileges = parsePrivileges(extractRoles(profile));
  const held = Object.keys(privileges) as ROLE_TYPE[];
  return {
    userName,
    displayName,
    email: profile.email ?? '',
    idpProvider,
    privileges,
    effectiveRole: highestRole(held),
    roles: capabilityRoles(held),
    firstName,
    lastName,
    providerUsername: idpProvider ? `${idpProvider}\\${userName}` : undefined,
  };
};

/**
 * Role name list → privileges: for each canonical role, the 8-digit
 * FOREST_CLIENT scopes it carries (so the org picker can list them), or null
 * for an unscoped (ministry) grant. FAM: sidecars are skipped.
 */
export function parsePrivileges(input: string[]): USER_PRIVILEGE_TYPE {
  const result: USER_PRIVILEGE_TYPE = {};
  for (const item of input) {
    if (item.startsWith(FAM_SIDECAR_PREFIX)) continue;
    const canonical = canonicalRoleFor(item);
    if (!canonical) continue;
    const client = parseFamRole(item).scopes.FOREST_CLIENT;
    if (client && /^\d{8}$/.test(client)) {
      const existing = result[canonical] ?? [];
      if (!existing.includes(client)) existing.push(client);
      result[canonical] = existing;
    } else if (!(canonical in result)) {
      result[canonical] = null;
    }
  }
  return result;
}

export interface ClientOrg {
  clientNumber: string;
  /** The highest role the user holds for this client. */
  role: ROLE_TYPE;
}

/**
 * Every forest client the user holds a client-scoped grant for, each with the
 * highest role held there, sorted by client number. Drives the org picker for
 * multi-client BCeID users.
 */
export function listClientOrgs(privileges: USER_PRIVILEGE_TYPE): ClientOrg[] {
  const byClient = new Map<string, ROLE_TYPE>();
  for (const role of AVAILABLE_ROLES) {
    const clientNumbers = privileges[role];
    if (!Array.isArray(clientNumbers)) continue;
    for (const cn of clientNumbers) {
      if (!byClient.has(cn)) byClient.set(cn, role); // AVAILABLE_ROLES is highest-first
    }
  }
  return [...byClient.entries()]
    .map(([clientNumber, role]) => ({ clientNumber, role }))
    .sort((a, b) => a.clientNumber.localeCompare(b.clientNumber));
}
