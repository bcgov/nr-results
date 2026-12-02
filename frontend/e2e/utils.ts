import path from 'node:path';

import type { BrowserContext, Page, Route } from '@playwright/test';

// E2E_BASE_URL is set by `.github/workflows/reusable-tests.yml` at step
// level (resolved from the PR slot or test/prod target). For local hand-runs,
// export it explicitly:
//   E2E_BASE_URL=http://localhost:3000 npm run e2e
// Failing fast here beats silently targeting a stale dev URL.
if (!process.env.E2E_BASE_URL) {
  throw new Error(
    'E2E_BASE_URL is not set. Export it before running Playwright ' +
      '(e.g. `E2E_BASE_URL=http://localhost:3000 npm run e2e`).',
  );
}

export const baseURL = process.env.E2E_BASE_URL;

/** Path to the saved auth state produced by auth.setup.ts. */
export const STORAGE_STATE = path.join(import.meta.dirname, '.auth', 'user.json');

/**
 * Path to the saved **sessionStorage** snapshot, which is where the OIDC tokens
 * actually live.
 *
 * Playwright's `storageState` captures cookies and localStorage — and nothing
 * else. oidc-client-ts keeps the tokens in sessionStorage (a deliberate choice
 * in `src/services/keycloak.ts`), so `user.json` no longer carries a session on
 * its own and this file is saved and restored alongside it (e2e/fixtures.ts).
 */
export const SESSION_STORAGE_STATE = path.join(
  import.meta.dirname,
  '.auth',
  'session-storage.json',
);

/**
 * Navigate to a route on the protected side of the SPA and wait until the
 * Layout header has rendered — that means AuthProvider has finished
 * bootstrapping and we're past the white `<Loading withOverlay>` screen.
 *
 * On timeout, dumps current URL + a body excerpt so we can tell whether the
 * SPA stayed on the loading overlay, redirected to /unauthorized, crashed
 * into the global error boundary, etc.
 */
export const gotoProtected = async (page: Page, path: string): Promise<void> => {
  // Capture browser console messages and page errors during this navigation.
  const consoleMessages: string[] = [];
  const pageErrors: string[] = [];
  const onConsole = (msg: { type(): string; text(): string }) => {
    consoleMessages.push(`[${msg.type()}] ${msg.text()}`);
  };
  const onPageError = (err: Error) => {
    pageErrors.push(err.message);
  };
  page.on('console', onConsole);
  page.on('pageerror', onPageError);

  try {
    await page.goto(path);
    await page.getByTestId('bc-header__header').waitFor({ timeout: 30_000 });
  } catch (err) {
    const url = page.url();
    const title = await page.title().catch(() => '(unavailable)');
    const readyState = await page.evaluate(() => document.readyState).catch(() => '(unavailable)');
    const bodyHTML = await page
      .evaluate(() => document.body?.innerHTML?.slice(0, 1500) ?? '(no body)')
      .catch(() => '(unavailable)');
    const rootContent = await page
      .evaluate(() => document.getElementById('root')?.innerHTML?.slice(0, 800) ?? '(no #root)')
      .catch(() => '(unavailable)');
    const loadingVisible = await page
      .getByTestId('loading')
      .isVisible()
      .catch(() => false);
    throw new Error(
      `gotoProtected("${path}") failed to find the Layout header.\n` +
        `  Current URL  : ${url}\n` +
        `  Page title   : ${title}\n` +
        `  readyState   : ${readyState}\n` +
        `  Loading?     : ${loadingVisible}\n` +
        `  #root excerpt: ${rootContent}\n` +
        `  body excerpt : ${bodyHTML}\n` +
        `  Console (${consoleMessages.length}): ${consoleMessages.slice(-15).join(' | ') || '(none)'}\n` +
        `  Page errors (${pageErrors.length}): ${pageErrors.join(' | ') || '(none)'}\n` +
        `  Original     : ${err instanceof Error ? err.message : String(err)}`,
    );
  } finally {
    page.off('console', onConsole);
    page.off('pageerror', onPageError);
  }
};

interface CachedAsset {
  status: number;
  contentType: string;
  body: Buffer;
}

/** Per worker; the suite runs with one worker, so the bundle is fetched once per run. */
const staticAssetCache = new Map<string, CachedAsset>();

const STATIC_ASSET_PATH =
  /^\/(assets|fonts)\/|^\/config\.js$|\.(js|mjs|tsx?|css|scss|woff2?|ttf|otf|png|jpe?g|gif|svg|ico)$/i;

/** True when `pathname` is a static frontend file rather than an SPA route or an API call. */
export const isStaticAssetPath = (pathname: string): boolean =>
  !pathname.startsWith('/api/') && STATIC_ASSET_PATH.test(pathname);

/**
 * Serves a GET for a static file (and, with `cacheDocuments`, the SPA's HTML shell,
 * which is the same document for every route) from memory after its first fetch.
 * Playwright gives each test a fresh browser context, which empties the HTTP cache,
 * so without this every test re-downloads the whole bundle. Hundreds of page loads in
 * a few minutes overwhelm the slot's single small Caddy + Coraza pod: it starts
 * dropping and stalling connections mid-run (`net::ERR_ABORTED`, then timeouts),
 * which is how nr-fta's suite found it too.
 */
export const fulfillWithAssetCache = async (
  route: Route,
  options: { cacheDocuments?: boolean } = {},
): Promise<void> => {
  const request = route.request();
  const isDoc = request.resourceType() === 'document';
  if (request.method() !== 'GET' || (isDoc && !options.cacheDocuments)) {
    await route.continue();
    return;
  }
  const url = new URL(request.url());
  // Keep the query: the Vite dev server versions modules with it.
  const key = isDoc ? '__spa_document__' : url.pathname + url.search;
  const cached = staticAssetCache.get(key);
  if (cached) {
    await route.fulfill(cached);
    return;
  }
  try {
    const response = await route.fetch({ timeout: 15_000 });
    const asset = {
      status: response.status(),
      contentType: response.headers()['content-type'] ?? 'application/octet-stream',
      body: await response.body(),
    };
    if (asset.status === 200) staticAssetCache.set(key, asset);
    await route.fulfill(asset);
  } catch {
    await route.abort('timedout').catch(() => undefined);
  }
};

/** Caches the app's static files across tests (documents and `/api/` stay live). */
export const installStaticAssetCache = async (context: BrowserContext): Promise<void> => {
  const { origin } = new URL(baseURL);
  await context.route(
    (url) => url.origin === origin && isStaticAssetPath(url.pathname),
    (route) => fulfillWithAssetCache(route),
  );
};
