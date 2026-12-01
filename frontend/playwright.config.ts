import { defineConfig, devices } from '@playwright/test';

import { baseURL, STORAGE_STATE } from './e2e/utils';

/**
 * Playwright E2E config — mirrors nr-rept's structure.
 *
 * Auth flow:
 *   1. `npm run e2e:login` runs the `setup` project headed, parks at the IDIR
 *      login page, and saves cookies + localStorage to e2e/.auth/user.json
 *      once you successfully sign in.
 *   2. All other projects start from that storageState so each test boots
 *      already-authenticated.
 *
 * Override the target with E2E_BASE_URL (e.g. http://localhost:3000 for local).
 */
/** Signed-in browser projects skip the signed-out and the opt-in write specs. */
const SIGNED_IN_IGNORE = [/public\//, /writes\//];

export default defineConfig({
  // 30s ceiling per test attempt (and per individual wait in the specs).
  // Keeping it tight bounds the blast radius of any hang: with retries: 2 a
  // stuck test costs ~1.5 min, and fails legibly rather than masquerading as
  // "slow CI". The sign-in setup project keeps its own longer budget below.
  timeout: 30_000,
  testDir: './e2e',
  // Serial execution. We share one rotating Keycloak refresh token across
  // specs (see e2e/fixtures.ts); parallel workers race that renewal and
  // intermittently leave some contexts stuck on the white `<Loading>` overlay.
  workers: 1,
  fullyParallel: false,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  // Stop the whole run as soon as one test has failed for good. Playwright
  // only counts a test here once it has exhausted its retries, so a flaky
  // test that passes on retry #1/#2 doesn't trip it — but a real failure
  // ends the run instead of burning time on the rest of the suite.
  maxFailures: 1,
  reporter: [['line'], ['list', { printSteps: true }], ['html', { open: 'never' }]],
  use: {
    baseURL,
    // Never trace in CI. Every trace embeds the context's storageState, i.e.
    // the e2e account's Keycloak SSO cookies and tokens, and CI uploads
    // playwright-report as an artifact on a public repo. Playwright offers no
    // way to scrub it. Reproduce locally with traces instead.
    trace: process.env.CI ? 'off' : 'on-first-retry',
    screenshot: 'only-on-failure',
  },

  projects: [
    // Signed-out checks; no credentials needed (CI runs these on every deploy).
    {
      name: 'public',
      testMatch: /public\/.*\.spec\.ts/,
      use: { ...devices['Desktop Chrome'] },
    },
    {
      name: 'setup',
      testMatch: /auth\.setup\.ts/,
      // Sign-in spans Keycloak → Azure AD → TOTP, and the TOTP helper can
      // wait up to ~30s for a fresh code window, so it can't fit in 30s.
      timeout: 60_000,
      // No trace, screenshot or video for sign-in. A trace records every
      // action's arguments verbatim (Playwright redacts nothing), so a retried
      // setup would write the IDIR password into playwright-report, which CI
      // uploads as an artifact on a public repo. A screenshot can catch the
      // MFA page. Debug sign-in locally instead.
      use: { ...devices['Desktop Chrome'], trace: 'off', screenshot: 'off', video: 'off' },
    },
    // Signed-in, read-only smoke of every ported screen (e2e/signed-in/).
    {
      name: 'chromium',
      testIgnore: SIGNED_IN_IGNORE,
      use: {
        ...devices['Desktop Chrome'],
        storageState: STORAGE_STATE,
      },
      dependencies: ['setup'],
    },
    // Opt-in write flows that clean up after themselves (e2e/writes/). Every
    // spec skips unless E2E_ALLOW_WRITES=true; see e2e/README.md for the data
    // each one touches.
    {
      name: 'writes',
      testMatch: /writes\/.*\.spec\.ts/,
      use: {
        ...devices['Desktop Chrome'],
        storageState: STORAGE_STATE,
      },
      dependencies: ['setup'],
    },
    {
      name: 'Google Chrome',
      testIgnore: SIGNED_IN_IGNORE,
      use: {
        ...devices['Desktop Chrome'],
        channel: 'chrome',
        storageState: STORAGE_STATE,
      },
      dependencies: ['setup'],
    },
    {
      name: 'firefox',
      testIgnore: SIGNED_IN_IGNORE,
      use: {
        ...devices['Desktop Firefox'],
        storageState: STORAGE_STATE,
      },
      dependencies: ['setup'],
    },
    {
      name: 'safari',
      testIgnore: SIGNED_IN_IGNORE,
      use: {
        ...devices['Desktop Safari'],
        storageState: STORAGE_STATE,
      },
      dependencies: ['setup'],
    },
    {
      name: 'Microsoft Edge',
      testIgnore: SIGNED_IN_IGNORE,
      use: {
        ...devices['Desktop Edge'],
        channel: 'msedge',
        storageState: STORAGE_STATE,
      },
      dependencies: ['setup'],
    },
  ],
});
