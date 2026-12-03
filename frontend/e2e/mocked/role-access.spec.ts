import { expect, test, type Page } from '@playwright/test';

import { signInAs, type MockUser } from '../helpers/mockSession';
import { OPENING_TAB_SLUGS, PAGES, forbidden, navLink, pageHeading, sideNav } from '../helpers/nav';

/**
 * What each RESULTS role is offered and let into, for every role, from no account
 * at all: users are forged and the API is mocked (helpers/mockSession.ts). The
 * menu and the route guard read the actions GET /me returns, which the mock builds
 * from the backend's own webade-action-grants.csv, so this checks the SPA's rules
 * against the grants the server enforces. What the server refuses is the backend
 * controller tests' job.
 *
 * The expectations are written out by hand rather than computed from the grants
 * or routes/routePaths.ts, so changing who may do what has to be done twice, on
 * purpose. They follow legacy ACTION_LNK, quirks included: VIEW_ONLY may open
 * Annual Silviculture, FRPA 108, Standards Admin and Treatment Regimes (their
 * screens refuse its buttons), and PREVIEW alone opens nothing but Reports
 * (legacy gave Preview only buttons; it is always held with another role).
 */

const SEARCH = [
  'opening-search',
  'activity-search',
  'su-search',
  'client-search',
  'bgc-search',
  'activity-code-search',
  'silv-system-search',
  'objective-search',
  'standards-search',
  'damage-agent-search',
];
const OPENINGS = ['inbox', 'opening-inquiry'];
const PROJECTS = ['project-search', 'project-maintain'];
const EVENT_TRACKING = ['et-openings', 'et-standards'];

/** Menu entries (navIds) per role, for an IDIR user holding only that role. */
const MENU: Record<string, string[]> = {
  RESULTS_SYSTEM_ADMIN: [
    ...SEARCH,
    ...OPENINGS,
    ...PROJECTS,
    'annual-silv',
    'amalgamation',
    'frpa-108',
    'standards-admin',
    'activity-codes',
    'treatment-regimes',
    'district-options',
    ...EVENT_TRACKING,
    'reports',
  ],
  RESULTS_APPROVAL: [
    ...SEARCH,
    ...OPENINGS,
    'annual-silv',
    'amalgamation',
    'frpa-108',
    'standards-admin',
    'treatment-regimes',
    'district-options',
    ...EVENT_TRACKING,
    'reports',
  ],
  RESULTS_PREVIEW: ['reports'],
  RESULTS_DECLARATION: [
    ...SEARCH,
    ...OPENINGS,
    'annual-silv',
    'amalgamation',
    'frpa-108',
    'standards-admin',
    'treatment-regimes',
    ...EVENT_TRACKING,
    'reports',
  ],
  RESULTS_UPDATE: [
    ...SEARCH,
    ...OPENINGS,
    'annual-silv',
    'amalgamation',
    'frpa-108',
    'standards-admin',
    'treatment-regimes',
    ...EVENT_TRACKING,
    'reports',
  ],
  RESULTS_REPORTING: [
    ...SEARCH,
    ...OPENINGS,
    'annual-silv',
    'frpa-108',
    'standards-admin',
    'treatment-regimes',
    ...EVENT_TRACKING,
    'reports',
  ],
  RESULTS_VIEW_ONLY: [
    ...SEARCH,
    ...OPENINGS,
    'annual-silv',
    'frpa-108',
    'standards-admin',
    'treatment-regimes',
    ...EVENT_TRACKING,
    'reports',
  ],
  // Project roles are not main roles: no Reports (ministry users with a main role only).
  RESULTS_PROJECT_UPDATE: PROJECTS,
  RESULTS_PROJECT_VIEW: PROJECTS,
};

/** Opening tabs per role. */
const ALL_BUT_PROJECTS = OPENING_TAB_SLUGS.filter((s) => s !== 'projects');
const TABS: Record<string, readonly string[]> = {
  RESULTS_SYSTEM_ADMIN: OPENING_TAB_SLUGS,
  RESULTS_APPROVAL: ALL_BUT_PROJECTS,
  RESULTS_PREVIEW: [],
  RESULTS_DECLARATION: ALL_BUT_PROJECTS,
  RESULTS_UPDATE: ALL_BUT_PROJECTS,
  RESULTS_REPORTING: ALL_BUT_PROJECTS,
  RESULTS_VIEW_ONLY: ALL_BUT_PROJECTS,
  RESULTS_PROJECT_UPDATE: ['projects'],
  RESULTS_PROJECT_VIEW: ['projects'],
};

/** Where `/` lands (routes/access.ts defaultRoute). */
const LANDING: Record<string, string> = {
  RESULTS_PREVIEW: '/reports',
  RESULTS_PROJECT_UPDATE: '/projects/search',
  RESULTS_PROJECT_VIEW: '/projects/search',
};

const ROLES = Object.keys(MENU);

/** Section labels in menu order that hold at least one of `navIds`. */
const sectionsOf = (navIds: string[]) => [
  ...new Set(PAGES.filter((p) => navIds.includes(p.navId)).map((p) => p.section)),
];

/** Waits for the signed-in shell (the header renders once /me has answered). */
const openShell = async (page: Page, path: string) => {
  await page.goto(path);
  await expect(page.getByTestId('bc-header__header')).toBeVisible();
};

const signIn = (page: Page, user: MockUser) => signInAs(page.context(), user);

test.describe('without a RESULTS role', () => {
  test('signed out, a deep link offers only the sign-in', async ({ page }) => {
    await page.goto('/search/openings');
    await expect(page.getByTestId('landing-button__idir')).toBeVisible();
    await expect(page.getByTestId('landing-button__bceid')).toBeVisible();
    await expect(sideNav(page)).toHaveCount(0);
  });

  for (const [name, tokenRoles] of [
    ['no role', []],
    ['only another application’s role', ['FTA_ADMIN']],
    ['only a FAM expiry marker', ['FAM:EXPIRES:2030-01-01:RESULTS_SYSTEM_ADMIN']],
  ] as const) {
    test(`signed in with ${name}, access is refused`, async ({ page }) => {
      await signIn(page, { roles: [], tokenRoles: [...tokenRoles] });
      await page.goto('/search/openings');
      await expect(page.getByTestId('unauthorized-title')).toBeVisible();
      await expect(sideNav(page)).toHaveCount(0);
    });
  }
});

for (const role of ROLES) {
  test.describe(role, () => {
    const allowed = MENU[role];

    test('menu shows exactly its sections and entries', async ({ page }) => {
      await signIn(page, { roles: [role] });
      await openShell(page, '/');
      await expect(page).toHaveURL(new RegExp(`${LANDING[role] ?? '/search/openings'}$`));
      await expect(sideNav(page).locator('.cds--side-nav__submenu-title')).toHaveText(
        sectionsOf(allowed),
      );
      for (const p of PAGES) {
        await expect(navLink(page, p.navId), `${p.navId} in the menu`).toHaveCount(
          allowed.includes(p.navId) ? 1 : 0,
        );
      }
    });

    test('route guard opens allowed pages and refuses the rest', async ({ page }) => {
      test.setTimeout(120_000);
      await signIn(page, { roles: [role] });
      for (const p of PAGES) {
        await openShell(page, p.path);
        // The opening shell opens for anyone who may enter one of its tabs
        // (routes/openingTabs.ts), so project-only users reach it for the Projects
        // tab although Opening Inquiry is not in their menu.
        const reachable =
          allowed.includes(p.navId) || (p.path === '/openings' && TABS[role].length > 0);
        if (reachable) {
          await expect(pageHeading(page, p.heading), `${p.path} opens`).toBeVisible();
          await expect(forbidden(page)).toHaveCount(0);
        } else {
          await expect(forbidden(page), `${p.path} is refused`).toBeVisible();
        }
      }
    });

    test('opening tabs follow their entry actions', async ({ page }) => {
      test.setTimeout(90_000);
      await signIn(page, { roles: [role] });
      for (const slug of OPENING_TAB_SLUGS) {
        await openShell(page, `/openings/1001/${slug}`);
        if (TABS[role].includes(slug)) {
          await expect(forbidden(page), `${slug} tab opens`).toHaveCount(0);
        } else {
          await expect(forbidden(page), `${slug} tab is refused`).toBeVisible();
        }
      }
    });
  });
}

test.describe('licensees (BCeID Business)', () => {
  test('a licensee is not offered Reports, and the page refuses them', async ({ page }) => {
    await signIn(page, { roles: ['RESULTS_UPDATE'], idp: 'BCEID' });
    await openShell(page, '/search/openings');
    await expect(pageHeading(page, 'Opening Tenure Search')).toBeVisible();
    await expect(navLink(page, 'opening-search')).toHaveCount(1);
    await expect(navLink(page, 'reports')).toHaveCount(0);
    await openShell(page, '/reports');
    await expect(forbidden(page)).toBeVisible();
  });

  test('a licensee with several clients picks one first', async ({ page }) => {
    await signIn(page, {
      roles: [],
      idp: 'BCEID',
      tokenRoles: [
        'RESULTS_UPDATE_FOREST_CLIENT-00012345',
        'RESULTS_UPDATE_FOREST_CLIENT-00067890',
      ],
    });
    await page.goto('/search/openings');
    await expect(page).toHaveURL(/\/org-select$/);
    await expect(page.getByTestId('org-select-button__continue')).toBeVisible();
  });
});

test('roles add up: UPDATE with PROJECT_VIEW gets both menus', async ({ page }) => {
  await signIn(page, { roles: ['RESULTS_UPDATE', 'RESULTS_PROJECT_VIEW'] });
  await openShell(page, '/');
  await expect(page).toHaveURL(/\/search\/openings$/);
  for (const id of [...MENU.RESULTS_UPDATE, ...PROJECTS]) {
    await expect(navLink(page, id), `${id} in the menu`).toHaveCount(1);
  }
  await expect(navLink(page, 'district-options')).toHaveCount(0);
});
