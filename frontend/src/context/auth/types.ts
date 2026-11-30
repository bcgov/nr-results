/**
 * RESULTS roles. They mirror the legacy WebADE roles 1:1 and the backend's
 * ca.bc.gov.nrs.results.api.security.ResultsRoles — keep the two in sync.
 *
 * The seven main roles are ranked (legacy ResultsUser.hasAuthority):
 *   SYSTEM_ADMIN > APPROVAL > PREVIEW > DECLARATION > UPDATE > REPORTING > VIEW_ONLY
 * Holding one implies every role below it. The two project roles sit outside
 * the ranking and gate only the project screens.
 */
export const ROLE_HIERARCHY = [
  'RESULTS_SYSTEM_ADMIN',
  'RESULTS_APPROVAL',
  'RESULTS_PREVIEW',
  'RESULTS_DECLARATION',
  'RESULTS_UPDATE',
  'RESULTS_REPORTING',
  'RESULTS_VIEW_ONLY',
] as const;

export const PROJECT_ROLES = ['RESULTS_PROJECT_UPDATE', 'RESULTS_PROJECT_VIEW'] as const;

export const AVAILABLE_ROLES = [...ROLE_HIERARCHY, ...PROJECT_ROLES] as const;

export type ROLE_TYPE = (typeof AVAILABLE_ROLES)[number];

/** Per role: the 8-digit forest clients it is scoped to, or null for an unscoped grant. */
export type USER_PRIVILEGE_TYPE = Partial<Record<ROLE_TYPE, string[] | null>>;

// IDIR (ministry staff) and BCeID Business (licensees), as in legacy RESULTS.
export const validIdpProviders = ['IDIR', 'BCEIDBUSINESS'] as const;

export type IdpProviderType = (typeof validIdpProviders)[number];

/** Provider passed to AuthProvider.login(); translated to the realm's `kc_idp_hint`. */
export type LoginProvider = 'idir' | 'bceid';

export type FamLoginUser = {
  providerUsername?: string;
  userName?: string;
  displayName?: string;
  email?: string;
  idpProvider?: IdpProviderType;
  /** Highest main role held (legacy usersRoleName), if any. */
  effectiveRole?: ROLE_TYPE;
  /**
   * Capability roles: the effective role, every main role below it, and any
   * project roles held. `roles.includes(X)` reads like legacy hasAuthority(X).
   */
  roles?: ROLE_TYPE[];
  authToken?: string;
  exp?: number;
  privileges: USER_PRIVILEGE_TYPE;
  firstName?: string;
  lastName?: string;
};
