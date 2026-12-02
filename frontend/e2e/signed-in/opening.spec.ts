import { expectOpeningLoaded, resolveOpeningId } from '../helpers/opening';
import {
  enterOrSkip,
  enterScreen,
  expect,
  expectNoErrors,
  firstEnabled,
  heading,
  note,
  settle,
  test,
  type Page,
} from '../helpers/smoke';
import { gotoProtected } from '../utils';

/**
 * Read-only smoke of the opening shell (legacy C3 tab set,
 * routes/openingTabs.ts) and each tab's screen and sub-screens. A tab whose
 * legacy entry action the role lacks shows the forbidden page; that is
 * asserted and the test is skipped.
 */

let openingId: string;

test.beforeEach(async ({ page }) => {
  openingId = await resolveOpeningId(page);
});

/** Opens `/openings/:id/<sub>`; skips the test (forbidden page verified) when the role may not enter the tab. */
async function openTab(page: Page, sub: string): Promise<void> {
  await enterOrSkip(page, `/openings/${openingId}/${sub}`);
  await expectOpeningLoaded(page, openingId);
  const slug = sub.split('/')[0];
  await expect(page.getByTestId(`opening-tab-${slug}`)).toHaveAttribute('aria-selected', 'true');
}

/**
 * Sub-screens with their own legacy entry action render "You are not authorized
 * to view this screen." inside the tab (CommentRoutes Gate); skip, noting it.
 */
async function skipIfScreenRefused(page: Page, screen: string): Promise<void> {
  const refused = page.getByText('You are not authorized to view this screen.');
  await settle(page);
  const isRefused = await refused.isVisible();
  test.skip(isRefused, `role may not enter ${screen} (refusal shown)`);
}

test('Openings menu: criteria Go opens the opening on Opening Inquiry', async ({ page }) => {
  // No menu oracle here: the menu entry needs RESULTS301, the /openings guard any tab's action.
  await enterOrSkip(page, '/openings');
  await expect(heading(page, 'Openings')).toBeVisible();
  await page.getByLabel('Opening Id', { exact: true }).fill(openingId);
  await page.getByRole('button', { name: 'Go', exact: true }).click();
  await page.waitForURL(new RegExp(`/openings/${openingId}/`));
  await expectOpeningLoaded(page, openingId);
  await expect(page.getByRole('tablist', { name: 'Opening tabs' })).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS301 Opening Inquiry', async ({ page }) => {
  await openTab(page, 'inquiry');
  await expect(heading(page, 'Opening Inquiry')).toBeVisible();
  await expect(page.getByTestId('tombstone-status')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS130/131 opening comments', async ({ page }) => {
  await openTab(page, 'inquiry/comments');
  await skipIfScreenRefused(page, 'RESULTS130');
  await expect(heading(page, 'Comment Summary')).toBeVisible();
  await expectNoErrors(page);
  await gotoProtected(page, `/openings/${openingId}/inquiry/comments/list`);
  await skipIfScreenRefused(page, 'RESULTS131');
  await expect(heading(page, 'Comment List')).toBeVisible();
  await expect(page.getByLabel('Type', { exact: true })).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS305 Multi-Tenure', async ({ page }) => {
  await openTab(page, 'multi-tenure');
  await expect(heading(page, 'Multi-Tenure')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS310 Stocking Standards, RESULTS313/314 history', async ({ page }) => {
  await openTab(page, 'stocking-standards');
  await expect(heading(page, 'Stocking Standards')).toBeVisible();
  await expectNoErrors(page);

  const history = page.getByRole('link', { name: 'SU History', exact: true });
  if ((await history.count()) === 0)
    return note('RESULTS310: no SU History link (no SU or no 313 action)');
  await history.click();
  await expect(heading(page, 'Stocking Standards History')).toBeVisible();
  await expectNoErrors(page);

  const details = await firstEnabled(page, 'Details');
  if (!details) return note('RESULTS313: no history rows with Details');
  await details.click();
  await expect(heading(page, 'Stocking Standard History Details')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS315 Activities, RESULTS316 disturbance and RESULTS317 activity detail', async ({
  page,
}) => {
  await openTab(page, 'activities');
  await expect(heading(page, 'RESULTS315 - Activities')).toBeVisible();
  await expect(page.getByLabel('Activity Status')).toBeVisible();
  await expectNoErrors(page);

  const rows = page.locator('.activities__table tbody tr');
  const dn = page.getByRole('cell', { name: 'DN', exact: true });
  const disturbance = rows.filter({ has: dn });
  const activity = rows.filter({ hasNot: dn });

  const dnDetails = disturbance.getByRole('button', { name: 'Details', exact: true }).first();
  if ((await disturbance.count()) > 0 && (await dnDetails.isEnabled())) {
    await dnDetails.click();
    await expect(heading(page, 'RESULTS316 - Disturbance Results')).toBeVisible();
    await expect(page.getByTestId('atu-id')).toBeVisible();
    await expectNoErrors(page);
    await page.goBack();
    await expect(heading(page, 'RESULTS315 - Activities')).toBeVisible();
  } else {
    note('RESULTS315: no DN (disturbance) row with Details');
  }

  const actDetails = activity.getByRole('button', { name: 'Details', exact: true }).first();
  if ((await activity.count()) > 0 && (await actDetails.isEnabled())) {
    await actDetails.click();
    await expect(heading(page, /RESULTS317 - Maintain Activity Detail/)).toBeVisible();
    await expectNoErrors(page);
  } else {
    note('RESULTS315: no non-DN activity row with Details');
  }
});

test('RESULTS521 Opening Projects', async ({ page }) => {
  await openTab(page, 'projects');
  await expect(heading(page, 'Projects')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS320 Forest Cover, RESULTS321 detail and RESULTS329 history', async ({ page }) => {
  await openTab(page, 'forest-cover');
  await expect(heading(page, 'RESULTS320 - Forest Cover Summary')).toBeVisible();
  await expectNoErrors(page);

  const details = await firstEnabled(page, 'Details');
  if (details) {
    await details.click();
    await expect(heading(page, 'RESULTS321 - Forest Cover Detail')).toBeVisible();
    await expectNoErrors(page);
    await page.goBack();
    await expect(heading(page, 'RESULTS320 - Forest Cover Summary')).toBeVisible();
  } else {
    note('RESULTS320: no forest cover rows with Details');
  }

  const history = page.getByRole('button', { name: 'Forest Cover History', exact: true });
  if (!(await history.isEnabled())) return note('RESULTS320: Forest Cover History disabled');
  await history.click();
  await expect(heading(page, 'RESULTS329 - Forest Cover History')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS325 Milestones', async ({ page }) => {
  await openTab(page, 'milestones');
  await expect(heading(page, 'Milestones')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS330 Land Status', async ({ page }) => {
  await openTab(page, 'land-status');
  await expect(heading(page, 'Land Status')).toBeVisible();
  await expectNoErrors(page);
});

test('RESULTS401 Attachments', async ({ page }) => {
  await openTab(page, 'attachments');
  await expect(heading(page, 'Attachments')).toBeVisible();
  await expect(page.getByLabel('Description', { exact: true })).toBeVisible();
  await expectNoErrors(page);
});

test('every opening tab is either enterable or refused with the forbidden page', async ({
  page,
}) => {
  await enterOrSkip(page, `/openings/${openingId}/inquiry`);
  const tabs = page.getByRole('tablist', { name: 'Opening tabs' }).getByRole('tab');
  const n = await tabs.count();
  expect(n).toBe(9);
  for (let i = 0; i < n; i++) {
    const tab = tabs.nth(i);
    const slug = ((await tab.getAttribute('data-testid')) ?? '').replace('opening-tab-', '');
    const enabled = await tab.isEnabled();
    const allowed = await enterScreen(page, `/openings/${openingId}/${slug}`);
    expect(allowed, `tab ${slug}: enabled in the tab bar iff the route guard allows it`).toBe(
      enabled,
    );
    if (!allowed) continue;
    await expectOpeningLoaded(page, openingId);
    await expectNoErrors(page);
  }
});
