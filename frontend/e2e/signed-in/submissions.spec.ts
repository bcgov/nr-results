import { enterOrSkip, expect, expectNoErrors, heading, test } from '../helpers/smoke';

/**
 * Data Submission menu: RESULTS108, RESULTS341, RESULTS345 (criteria render;
 * nothing is loaded or saved: Go on these screens can raise legitimate
 * eligibility rule messages for an arbitrary opening). XML Submission is a
 * link to ESF, not a screen.
 */

test('RESULTS108 FRPA 108 Application renders', async ({ page }) => {
  await enterOrSkip(page, '/submission/frpa-108', 'frpa-108');
  await expect(heading(page, 'RESULTS108 - FRPA 108 Application')).toBeVisible();
  await expect(page.getByLabel('Opening Id', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Go', exact: true })).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS341 Annual Silviculture Accomplishments renders', async ({ page }) => {
  await enterOrSkip(page, '/submission/annual-silviculture', 'annual-silv');
  await expect(heading(page, 'RESULTS341 - Annual Silviculture Accomplishments')).toBeVisible();
  await expect(page.getByLabel('District', { exact: true })).toBeVisible();
  await expect(page.getByLabel('Licence', { exact: true })).toBeVisible();
  await expect(page.getByLabel('Fiscal Year Ending', { exact: true })).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS345 Opening Amalgamation renders', async ({ page }) => {
  await enterOrSkip(page, '/submission/amalgamation', 'amalgamation');
  await expect(heading(page, 'RESULTS345 - Opening Amalgamation')).toBeVisible();
  await expect(page.getByLabel('Opening Id', { exact: true })).toBeVisible();
  await expectNoErrors(page);
});
