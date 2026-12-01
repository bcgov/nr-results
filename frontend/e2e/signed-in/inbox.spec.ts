import { E2E } from '../helpers/env';
import {
  enterOrSkip,
  ensureSelected,
  expect,
  expectNoErrors,
  hasRows,
  heading,
  note,
  runSearch,
  test,
  type Page,
} from '../helpers/smoke';

/**
 * RESULTS201 Inbox Search and, when rows exist (or ids are given), the
 * RESULTS205 Standards Proposal and RESULTS210 Amalgamation detail screens.
 * Read-only: no Approve / Accept / Submit button is pressed.
 */

/** Runs the inbox search with the default (or first) Admin Org Unit. */
async function searchInbox(page: Page): Promise<boolean> {
  await enterOrSkip(page, '/inbox', 'inbox');
  await expect(heading(page, 'Inbox Search')).toBeVisible();
  await ensureSelected(page.getByLabel('Org Unit', { exact: true }));
  await runSearch(page);
  return hasRows(page);
}

/** Clicks Details on the first inbox row of `type` whose Details is enabled; false when none. */
async function openFirst(page: Page, type: string): Promise<boolean> {
  const rows = page
    .locator('tbody tr')
    .filter({ has: page.getByRole('cell', { name: type, exact: true }) });
  const n = await rows.count();
  for (let i = 0; i < n; i++) {
    const details = rows.nth(i).getByRole('button', { name: 'Details', exact: true });
    if (await details.isEnabled()) {
      await details.click();
      return true;
    }
  }
  return false;
}

test('RESULTS201 Inbox Search runs', async ({ page }) => {
  await searchInbox(page);
  await expectNoErrors(page);
});

test('RESULTS205 Standards Proposal (inbox)', async ({ page }) => {
  if (E2E.inboxStandardsId) {
    await enterOrSkip(page, `/inbox/standards/${E2E.inboxStandardsId}`);
  } else {
    const rows = await searchInbox(page);
    const opened = rows && (await openFirst(page, 'Standards'));
    if (!opened) note('RESULTS201: no Standards row with Details (set E2E_INBOX_STANDARDS_ID)');
    test.skip(!opened, 'no inbox Standards row to open');
  }
  // A Draft regime opens RESULTS505 instead of 205.
  await expect(heading(page, /RESULTS(205|505) - Standards Proposal/)).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS210 Amalgamation Submission View (inbox)', async ({ page }) => {
  if (E2E.amalgamationId) {
    await enterOrSkip(page, `/inbox/amalgamations/${E2E.amalgamationId}`);
  } else {
    const rows = await searchInbox(page);
    const opened = rows && (await openFirst(page, 'Amalgamate'));
    if (!opened) note('RESULTS201: no Amalgamate row with Details (set E2E_AMALGAMATION_ID)');
    test.skip(!opened, 'no inbox Amalgamate row to open');
  }
  await expect(heading(page, 'Amalgamation Submission View')).toBeVisible();
  await expect(heading(page, 'Amalgamation List')).toBeVisible();
  await expect(page.getByTestId('submittedBy')).toBeAttached();
  await expectNoErrors(page);
});
