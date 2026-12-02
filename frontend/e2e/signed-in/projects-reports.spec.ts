import { enterOrSkip, expect, expectNoErrors, heading, note, test } from '../helpers/smoke';

/**
 * RESULTS525 Maintain Project (blank) and Reports against the real API. RESULTS520
 * Projects Search is in searches.spec.ts; running a report and the prompt rules are
 * covered against a mocked API in e2e/mocked/reports.spec.ts, as a real run here
 * would depend on the environment's data and can take minutes.
 */

test('RESULTS525 Maintain Project renders', async ({ page }) => {
  await enterOrSkip(page, '/projects/maintain', 'project-maintain');
  await expect(heading(page, 'Maintain Project')).toBeVisible();
  await expectNoErrors(page);
});

test('every report in the catalog opens and loads its prompt choices', async ({ page }) => {
  test.setTimeout(180_000);
  await enterOrSkip(page, '/reports', 'reports');
  await expect(heading(page, 'Available Reports')).toBeVisible();
  await expectNoErrors(page);

  const titles = await page
    .locator('.reports table')
    .getByRole('button')
    .evaluateAll((els) => els.map((e) => e.textContent?.trim() ?? ''));
  if (titles.length === 0) note('Reports: the catalog is empty');

  // A LIST prompt's choices run a query of its own (report.json options.sql): a broken
  // one answers 5xx, which the smoke guard fails on, or shows an error notification.
  for (const title of titles) {
    await test.step(title, async () => {
      await page.getByRole('button', { name: title, exact: true }).click();
      await expect(page.getByRole('heading', { level: 2, name: title, exact: true })).toBeFocused();
      await expect(page.getByRole('button', { name: 'Run report' })).toBeEnabled();
      await expectNoErrors(page);
    });
  }
});

test('a report asks for its required prompts before running', async ({ page }) => {
  await enterOrSkip(page, '/reports', 'reports');
  await expect(heading(page, 'Available Reports')).toBeVisible();
  const titles = await page
    .locator('.reports table')
    .getByRole('button')
    .evaluateAll((els) => els.map((e) => e.textContent?.trim() ?? ''));

  // The first report with a required text prompt (label ends " *"): empty those and Run.
  for (const title of titles) {
    await page.getByRole('button', { name: title, exact: true }).click();
    await expect(page.getByRole('button', { name: 'Run report' })).toBeEnabled();
    const required = page.locator('.results-form-grid').getByRole('textbox', { name: / \*$/ });
    const n = await required.count();
    if (n === 0) continue;
    for (let i = 0; i < n; i++) await required.nth(i).fill('');

    const runs: string[] = [];
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().includes('/reports/')) runs.push(r.url());
    });
    await page.getByRole('button', { name: 'Run report' }).click();
    await expect(page.getByText(/ is required\.$/).first()).toBeVisible();
    expect(runs, 'no report run was sent').toEqual([]);
    return;
  }
  note('Reports: no report has a required text prompt');
});
