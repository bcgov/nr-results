import { expect, test as base, type Locator, type Page } from '../fixtures';
import { gotoProtected, installStaticAssetCache } from '../utils';

/**
 * POSTs that read rather than write: the searches, the tombstone lookups, the
 * amalgamation selection checks (they validate an opening and return its row) and
 * a report run. Every other non-GET call is a write.
 */
const READ_ONLY_POSTS = [
  /-search$/,
  /\/search$/,
  /\/tombstone-search$/,
  /\/projects\/search$/,
  /\/select-primary$/,
  /\/add-to-list$/,
  /\/reports\/[^/]+$/,
];

/**
 * Shared test object for the signed-in smoke. On top of e2e/fixtures.ts
 * (rotating-token persistence) it:
 *
 * - clears the search screens' saved criteria/results (`results:*Search*`
 *   sessionStorage keys) on every page load, so a search spec never sees the
 *   previous test's results (fixtures.ts restores the whole sessionStorage);
 * - refuses every write: the suite shares the environment's database with
 *   everyone, and names no record it could safely change. A non-GET API call
 *   outside READ_ONLY_POSTS is aborted and fails the test;
 * - fails the test on an uncaught page error or any 5xx, 401 or 403 API
 *   response (a 403 means a screen offered what the server refuses). 4xx rule
 *   failures (422) are left to the specs: some screens legitimately answer them.
 */
export const test = base.extend<{ smokeGuards: void }>({
  // `runTest` rather than `use`: see the note in e2e/fixtures.ts.
  page: async ({ page }, runTest) => {
    await installStaticAssetCache(page.context());
    await page.addInitScript(() => {
      for (const key of Object.keys(window.sessionStorage)) {
        if (/^results:.*[Ss]earch/.test(key)) window.sessionStorage.removeItem(key);
      }
    });
    await runTest(page);
  },
  smokeGuards: [
    async ({ page }, runTest) => {
      const problems: string[] = [];
      await page.route('**/api/**', async (route) => {
        const request = route.request();
        const method = request.method();
        const path = new URL(request.url()).pathname;
        if (
          method === 'GET' ||
          method === 'HEAD' ||
          (method === 'POST' && READ_ONLY_POSTS.some((p) => p.test(path)))
        ) {
          await route.fallback();
          return;
        }
        problems.push(`write refused: ${method} ${path}`);
        await route.abort('blockedbyclient');
      });
      page.on('pageerror', (e) => problems.push(`page error: ${e.message}`));
      page.on('response', (r) => {
        const status = r.status();
        if ((status >= 500 || status === 401 || status === 403) && r.url().includes('/api/')) {
          problems.push(`${status} ${r.request().method()} ${r.url()}`);
        }
      });
      await runTest();
      expect(problems, 'writes, uncaught page errors or failed API calls').toEqual([]);
    },
    { auto: true },
  ],
});

export { expect };
export type { Locator, Page };

/** Every Carbon error notification (inline, actionable, toast). */
export const ERROR_NOTIFICATION =
  '.cds--inline-notification--error, .cds--actionable-notification--error, .cds--toast-notification--error';

/**
 * Waits for the document's network-idle state (bounded: map tiles may keep the
 * network busy; after an in-app navigation this
 * returns at once) and for every Carbon skeleton placeholder (the screens'
 * loading state) to disappear.
 */
export async function settle(page: Page): Promise<void> {
  await page.waitForLoadState('networkidle', { timeout: 10_000 }).catch(() => undefined);
  await expect(page.locator('.cds--skeleton__text, .cds--data-table.cds--skeleton')).toHaveCount(0);
}

/** After the page settles: no error notification and no "Not yet available" placeholder. */
export async function expectNoErrors(page: Page): Promise<void> {
  await settle(page);
  const errors = await page.locator(ERROR_NOTIFICATION).allInnerTexts();
  expect(errors, 'error notification(s) on the page').toEqual([]);
  await expect(page.getByText('Not yet available', { exact: true })).toHaveCount(0);
}

/** The side-nav entry for a menu id (routes/routePaths.ts NAV ids). Present only when the role may enter it. */
export const menuEntry = (page: Page, id: string): Locator =>
  page.locator(`[data-testid="side-nav-link-${id}"]`);

/**
 * Opens a protected route. Returns true when the screen rendered, false
 * (after asserting the forbidden page) when the role may not enter it.
 *
 * With `menuId`, the menu is the oracle: the side nav offers the entry exactly
 * when the route guard allows it, so the forbidden page must show iff the
 * entry is missing (this is the per-screen "forbidden" check).
 */
export async function enterScreen(page: Page, path: string, menuId?: string): Promise<boolean> {
  await gotoProtected(page, path);
  const forbidden = page.getByTestId('forbidden-title');
  let allowed: boolean;
  if (menuId) {
    allowed = (await menuEntry(page, menuId).count()) > 0;
    if (allowed) await expect(forbidden).toHaveCount(0);
    else await expect(forbidden).toBeVisible();
  } else {
    allowed = !(await forbidden.isVisible());
  }
  if (!allowed) {
    test.info().annotations.push({
      type: 'forbidden',
      description: `${path}: the signed-in role may not enter this screen; the forbidden page was shown`,
    });
  }
  return allowed;
}

/** `enterScreen`, skipping the rest of the test when the role may not enter the screen. */
export async function enterOrSkip(page: Page, path: string, menuId?: string): Promise<void> {
  const allowed = await enterScreen(page, path, menuId);
  test.skip(!allowed, `role may not use ${path} (forbidden page verified)`);
}

/** Records a sub-check that could not run for lack of data, without failing the test. */
export function note(description: string): void {
  test.info().annotations.push({ type: 'no-data', description });
}

/**
 * A page-level heading (PageLayout h1 or the screens' own h1/h2). Screens often repeat the
 * title as a section heading (RESULTS515 "District Options" h1 and h2), so take the first:
 * the title comes before its sections in the page.
 */
export const heading = (page: Page, name: string | RegExp): Locator =>
  page.getByRole('heading', { name, exact: typeof name === 'string' ? true : undefined }).first();

/** Picks the first non-blank option when the select is still blank (code lists load async). */
export async function ensureSelected(select: Locator): Promise<void> {
  await expect(select.locator('option:not([value=""])').first()).toBeAttached();
  if ((await select.inputValue()) !== '') return;
  const value = await select.locator('option:not([value=""])').first().getAttribute('value');
  if (value) await select.selectOption(value);
}

/** Clicks the form's Search button and waits for an outcome without errors. */
export async function runSearch(page: Page): Promise<void> {
  await page.getByRole('main').getByRole('button', { name: 'Search', exact: true }).click();
  await expectSearchOutcome(page);
}

/** How long a real search may run before the smoke calls it hung. */
export const SEARCH_TIMEOUT = 25_000;

/** "N rows returned", "Total search results: N", or empty state; no longer searching, no error. */
export async function expectSearchOutcome(page: Page): Promise<void> {
  // Real searches against the shared Oracle data can run well past the 5 s
  // default (the 2-year SIL56 search in helpers/opening.ts especially).
  await expect(page.getByRole('button', { name: 'Searching...' })).toHaveCount(0, {
    timeout: SEARCH_TIMEOUT,
  });
  await expect(
    page
      .getByText(/rows returned|Total search results:/)
      .or(page.getByText('No records found.', { exact: true }))
      .first(),
  ).toBeVisible();
  await expectNoErrors(page);
}

/** True when a search/list shows at least one row. */
export const hasRows = async (page: Page): Promise<boolean> =>
  (await page.getByText(/rows returned|Total search results: [1-9]/).count()) > 0;

/** The first enabled button with this name, or null. */
export async function firstEnabled(scope: Page | Locator, name: string): Promise<Locator | null> {
  const buttons = scope.getByRole('button', { name, exact: true });
  const n = await buttons.count();
  for (let i = 0; i < n; i++) {
    const b = buttons.nth(i);
    if (await b.isEnabled()) return b;
  }
  return null;
}
