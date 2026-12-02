import type { BrowserContext, Route } from '@playwright/test';

import { baseURL, fulfillWithAssetCache } from '../utils';

import { actionsFor } from './grants';
import { answerMockApi, type MockApi } from './mockApi';

/** The seven ranked main roles, highest first (src/context/auth/types.ts ROLE_HIERARCHY). */
export const MAIN_ROLES = [
  'RESULTS_SYSTEM_ADMIN',
  'RESULTS_APPROVAL',
  'RESULTS_PREVIEW',
  'RESULTS_DECLARATION',
  'RESULTS_UPDATE',
  'RESULTS_REPORTING',
  'RESULTS_VIEW_ONLY',
] as const;

export const PROJECT_ROLES = ['RESULTS_PROJECT_UPDATE', 'RESULTS_PROJECT_VIEW'] as const;

export type Role = (typeof MAIN_ROLES)[number] | (typeof PROJECT_ROLES)[number];

export interface MockUser {
  /** Canonical roles held (each is granted its own actions only; see helpers/grants.ts). */
  roles: readonly string[];
  /** IDIR (ministry) or BCeID Business (licensee). Default IDIR. */
  idp?: 'IDIR' | 'BCEID';
  /** BCeID only: the forest client every role is scoped to. Default 00012345. */
  clientNumber?: string;
  /** Raw token roles, when a test needs names that are not RESULTS roles. Overrides `roles`. */
  tokenRoles?: readonly string[];
}

const highest = (roles: readonly string[]) => MAIN_ROLES.find((r) => roles.includes(r)) ?? null;

/** Capability roles, as the backend's /me returns them: the highest main role and every one below, plus project roles. */
const capabilityRoles = (roles: readonly string[]): string[] => {
  const top = highest(roles);
  const out: string[] = top ? [...MAIN_ROLES.slice(MAIN_ROLES.indexOf(top))] : [];
  for (const p of PROJECT_ROLES) if (roles.includes(p)) out.push(p);
  return out;
};

/** GET /v1/results/me for `user` (backend MeResponse), with the actions the grants give its roles. */
export const meFor = (user: MockUser) => {
  const idir = (user.idp ?? 'IDIR') === 'IDIR';
  const client = idir ? '' : (user.clientNumber ?? '00012345');
  return {
    userId: idir ? 'IDIR\\E2EROLE' : 'BCEID\\E2EROLE',
    displayName: 'E2E Role Check',
    identityProvider: idir ? 'IDIR' : 'BCEID',
    effectiveRole: highest(user.roles),
    roles: capabilityRoles(user.roles),
    ministry: idir,
    orgUnitNo: idir ? 1 : null,
    orgLevel: idir ? 'D' : '',
    clientNumber: client,
    clientNumbers: client ? [client] : [],
    actions: actionsFor(user.roles),
  };
};

/** The access-token claims the SPA reads (src/context/auth/authUtils.ts KeycloakProfile). */
const profileFor = (user: MockUser) => {
  const idir = (user.idp ?? 'IDIR') === 'IDIR';
  const client = user.clientNumber ?? '00012345';
  const tokenRoles =
    user.tokenRoles ?? (idir ? user.roles : user.roles.map((r) => `${r}_FOREST_CLIENT-${client}`));
  return {
    sub: idir ? 'e2e@azureidir' : 'e2e@bceidbusiness',
    preferred_username: idir ? 'e2e@azureidir' : 'e2e@bceidbusiness',
    identity_provider: idir ? 'azureidir' : 'bceidbusiness',
    ...(idir
      ? { idir_username: 'E2EROLE' }
      : { bceid_username: 'E2EROLE', bceid_business_name: 'E2E Licensee Ltd.' }),
    display_name: 'E2E Role Check',
    given_name: 'E2E',
    family_name: 'Role Check',
    email: 'e2e@example.invalid',
    client_roles: [...tokenRoles],
  };
};

/**
 * Routes every request: other origins are aborted (the realm, map tiles), the
 * app's own files are served from the run's cache (utils.ts fulfillWithAssetCache),
 * and `/api/` calls are answered by the mock.
 */
const routeMockApi = async (
  context: BrowserContext,
  me: ReturnType<typeof meFor>,
  api: MockApi,
): Promise<void> => {
  const { origin } = new URL(baseURL);
  await context.route('**/*', async (route: Route) => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) {
      await route.abort();
    } else if (url.pathname.startsWith('/api/')) {
      await answerMockApi(route, me, api);
    } else {
      // Nothing here differs per user, so the document and bundle come from memory.
      await fulfillWithAssetCache(route, { cacheDocuments: true });
    }
  });
};

/**
 * Signs this browser context in as `user`, with no identity provider and no backend.
 *
 * <p>The IDIR test account holds one role, and the realm cannot mint a token for
 * the others. The SPA's own rules read only the oidc-client-ts user in
 * sessionStorage and GET /me, so a forged user plus a canned /me exercise them for
 * any role. oidc-client-ts reads the user under `oidc.user:<authority>:<client>`;
 * every such read is answered with the forged user, so this needs neither the
 * deployment's realm settings nor a saved session.
 *
 * <p>The forged token would be refused by any backend, so every API call is
 * answered from {@link answerMockApi} and nothing leaves the app's origin (the
 * realm is never asked to renew). That proves what the screens show and send; what
 * the server refuses is proven by the backend's controller tests.
 */
export const signInAs = async (
  context: BrowserContext,
  user: MockUser,
  api: MockApi = {},
): Promise<void> => {
  const stored = JSON.stringify({
    access_token: 'forged-by-e2e',
    token_type: 'Bearer',
    scope: 'openid profile email',
    // Far enough off that the app never tries to renew it.
    expires_at: Math.floor(Date.now() / 1000) + 24 * 60 * 60,
    profile: profileFor(user),
  });

  await context.addInitScript((value: string) => {
    const getItem = Storage.prototype.getItem;
    Storage.prototype.getItem = function (this: Storage, key: string) {
      if (this === window.sessionStorage && key.startsWith('oidc.user:')) return value;
      return getItem.call(this, key);
    };
  }, stored);

  await routeMockApi(context, meFor(user), api);
};
