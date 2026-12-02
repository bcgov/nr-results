import { E2E } from '../helpers/env';
import { enterOrSkip, expect, expectNoErrors, heading, note, test } from '../helpers/smoke';

/**
 * Data Submission menu: RESULTS108, RESULTS341, RESULTS345 (criteria render;
 * nothing is loaded or saved: Go on these screens can raise legitimate
 * eligibility rule messages for an arbitrary opening) and the XML submission
 * list and detail (ESF replacement).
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

test('XML Submission list and detail', async ({ page }) => {
  await enterOrSkip(page, '/submission/xml', 'xml-submission');
  await expect(heading(page, 'XML Submission')).toBeVisible();
  await expect(heading(page, /^(My|All) submissions$/)).toBeVisible();
  await expect(page.getByLabel('Validation only (check the file, save nothing)')).toBeVisible();
  await expect(
    page
      .getByRole('table', { name: 'Submissions' })
      .or(page.getByText('No submissions.', { exact: true }))
      .first(),
  ).toBeVisible();
  await expectNoErrors(page);

  let id = E2E.xmlSubmissionId;
  if (!id) {
    const first = page.getByRole('table', { name: 'Submissions' }).locator('tbody a').first();
    if ((await first.count()) === 0) {
      note('XML submission list is empty (set E2E_XML_SUBMISSION_ID)');
      return;
    }
    id = (await first.innerText()).trim();
    await first.click();
  } else {
    await enterOrSkip(page, `/submission/xml/${id}`);
  }
  await expect(heading(page, `XML Submission ${id}`)).toBeVisible();
  // The summary (Status, File, Submitted...) shows only after a successful load. Error
  // notifications are not checked here: a rejected submission's file and per-opening outcome
  // messages are error notifications by design.
  await expect(page.locator('.xml-submission__summary')).toBeVisible();
  await expect(page.getByText('Unknown submission.', { exact: true })).toHaveCount(0);
});
