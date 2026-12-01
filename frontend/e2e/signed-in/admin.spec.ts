import { E2E } from '../helpers/env';
import {
  enterOrSkip,
  ensureSelected,
  expect,
  expectNoErrors,
  firstEnabled,
  hasRows,
  heading,
  note,
  runSearch,
  test,
  type Page,
} from '../helpers/smoke';

/**
 * Admin menu, read-only: RESULTS501 Standards Admin with RESULTS505/205
 * details, RESULTS510 Activity Maintenance, RESULTS515 District Options,
 * RESULTS530 Treatment Regime List and RESULTS531 details. Only Go / Search /
 * Details are pressed; never Save, Update or Delete.
 */

/** Presses Go and waits for "N rows returned" / "No records found." without errors. */
async function go(page: Page): Promise<void> {
  await page.getByRole('button', { name: 'Go', exact: true }).click();
  await expect(
    page
      .getByText(/rows returned/)
      .or(page.getByText('No records found.', { exact: true }))
      .first(),
  ).toBeVisible();
  await expectNoErrors(page);
}

test('RESULTS501 Standards Admin and RESULTS505/205 details', async ({ page }) => {
  if (E2E.standardsId) {
    await enterOrSkip(page, `/standards/${E2E.standardsId}`);
  } else {
    await enterOrSkip(page, '/admin/standards', 'standards-admin');
    await expect(heading(page, 'Standards Admin')).toBeVisible();
    await page.getByLabel('Default Standards Indicator').selectOption('Y');
    await runSearch(page);
    const details = (await hasRows(page)) ? await firstEnabled(page, 'Details') : null;
    if (!details) note('RESULTS501: no row with Details (set E2E_STANDARDS_ID)');
    test.skip(!details, 'no standards regime to open');
    await details!.click();
  }
  await expect(heading(page, /RESULTS(505|205) - Standards Proposal/)).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS510 Activity Maintenance lists a base', async ({ page }) => {
  await enterOrSkip(page, '/admin/activity-codes', 'activity-codes');
  await expect(heading(page, 'Activity Maintenance')).toBeVisible();
  await ensureSelected(page.getByLabel('Base', { exact: true }));
  await go(page);
});

test('RESULTS515 District Options loads a district', async ({ page }) => {
  await enterOrSkip(page, '/admin/district-options', 'district-options');
  await expect(heading(page, 'District Options')).toBeVisible();
  await ensureSelected(page.getByLabel('District', { exact: true }));
  await page.getByRole('button', { name: 'Go', exact: true }).click();
  await expect(page.getByLabel('Autogenerate Opening Numbers')).toBeVisible();
  await expect(page.getByLabel('District Inbox Email')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS530 Treatment Regime List and RESULTS531 details', async ({ page }) => {
  await enterOrSkip(page, '/admin/treatment-regimes', 'treatment-regimes');
  await expect(heading(page, 'Treatment Regime List')).toBeVisible();
  await ensureSelected(page.getByLabel('Org Unit', { exact: true }));
  await go(page);
  const details = (await hasRows(page)) ? await firstEnabled(page, 'Details') : null;
  if (!details) return note('RESULTS530: no treatment regime with Details for this org unit');
  await details.click();
  // RESULTS531 has its own entry action; a refused role sees the forbidden page.
  const title = heading(page, 'Treatment Regime Details');
  const forbidden = page.getByTestId('forbidden-title');
  await expect(title.or(forbidden).first()).toBeVisible();
  if (await forbidden.isVisible()) return note('RESULTS531: forbidden for this role');
  await expectNoErrors(page);
});
