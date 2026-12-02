import { expect, test } from '@playwright/test';

/**
 * Signed-out smoke test: runs in CI without IDIR credentials. Proves the SPA,
 * Caddy and the runtime config.js are served and the shell renders.
 */
test('landing page offers IDIR and BCeID sign-in', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByTestId('landing-title')).toHaveText('RESULTS');
  await expect(page.getByTestId('landing-button__idir')).toBeVisible();
  await expect(page.getByTestId('landing-button__bceid')).toBeVisible();
});

test('every deep link falls back to the landing page when signed out', async ({ page }) => {
  await page.goto('/search/openings');
  await expect(page.getByTestId('landing-title')).toBeVisible();
});
