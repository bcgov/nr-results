import { expect, test, type Page, type Request } from '@playwright/test';

import { expectFieldError, file, reply, ruleFailure, type MockApi } from '../helpers/mockApi';
import { signInAs } from '../helpers/mockSession';
import { pageHeading } from '../helpers/nav';

/**
 * Reports (legacy Reports > JCRS folder, now run in the API; docs/reports.md) against a
 * made-up catalog: picking a report, its prompts by type, the required-prompt check,
 * running it (request, spinner, download) and the API's prompt errors.
 */

const EXTRACT = {
  id: 'E2E_EXTRACT',
  title: 'E2E Extract - CSV',
  group: 'Extracts',
  formats: ['CSV'],
  prompts: [
    { name: 'P_ORG', label: 'Org Unit', type: 'LIST', multi: true, required: true },
    { name: 'P_FROM', label: 'From Date', type: 'DATE', multi: false, required: false },
    { name: 'P_LICENCE', label: 'Licence Number', type: 'TEXT', multi: false, required: true },
    {
      name: 'P_OP',
      label: 'Operator',
      type: 'OPERATOR',
      multi: false,
      required: true,
      defaultValue: '>=',
    },
    { name: 'P_ACTIVE', label: 'Active Only', type: 'BOOLEAN', multi: false, required: false },
  ],
};

const SUMMARY = {
  id: 'E2E_SUMMARY',
  title: 'E2E Summary Report',
  group: 'Reports',
  formats: ['PDF', 'CSV'],
  prompts: [],
};

/** Enough reports that the one picked last sits well below the fold. */
const FILLER = Array.from({ length: 40 }, (_, i) => ({
  id: `E2E_FILLER_${i}`,
  title: `E2E Filler Report ${String(i).padStart(2, '0')}`,
  group: 'Reports',
  formats: ['PDF'],
  prompts: [],
}));

const OPTIONS: Record<string, { value: string; label: string }[]> = {
  P_ORG: [
    { value: '1', label: 'DAA - Alpha District' },
    { value: '2', label: 'DBB - Beta District' },
  ],
  P_OP: [
    { value: '=', label: 'Equal To' },
    { value: '>=', label: 'Greater Than Or Equal' },
  ],
};

const api = (extra: MockApi = {}): MockApi => ({
  'GET /v1/results/reports': [EXTRACT, SUMMARY, ...FILLER],
  'GET ^/v1/results/reports/[^/]+/prompts/([^/]+)/options$': (_r: Request, m: RegExpMatchArray) =>
    OPTIONS[m[1]] ?? [],
  ...extra,
});

const signIn = (page: Page, extra?: MockApi) =>
  signInAs(page.context(), { roles: ['RESULTS_VIEW_ONLY'] }, api(extra));

const formTitle = (page: Page, title: string) =>
  page.getByRole('heading', { level: 2, name: title, exact: true });

/** The form's own Clear (a multi-select with a selection has a Clear of its own). */
const clearButton = (page: Page) =>
  page.locator('.results-form-actions').getByRole('button', { name: 'Clear', exact: true });

test('lists the catalog by group with each report’s formats', async ({ page }) => {
  await signIn(page);
  await page.goto('/reports');
  await expect(pageHeading(page, 'Reports')).toBeVisible();
  await expect(page.getByRole('heading', { level: 3, name: 'Extracts' })).toBeVisible();
  await expect(page.getByRole('table', { name: 'Extracts' }).getByRole('row')).toHaveCount(2);
  await expect(page.getByRole('table', { name: 'Reports' }).getByRole('row')).toHaveCount(
    1 + 1 + FILLER.length,
  );
  await expect(
    page.getByRole('row').filter({ hasText: SUMMARY.title }).getByRole('cell').nth(1),
  ).toHaveText('PDF, CSV');
});

test('an empty catalog says so', async ({ page }) => {
  await signIn(page, { 'GET /v1/results/reports': [] });
  await page.goto('/reports');
  await expect(page.getByText('No reports available')).toBeVisible();
});

test('a catalog that fails to load shows the error', async ({ page }) => {
  await signIn(page, {
    'GET /v1/results/reports': reply(500, { message: 'The report list could not be loaded.' }),
  });
  await page.goto('/reports');
  await expect(page.getByText('The report list could not be loaded.').first()).toBeVisible();
});

test('picking a report far down the list scrolls up to its criteria and focuses them', async ({
  page,
}) => {
  await signIn(page);
  await page.setViewportSize({ width: 1280, height: 600 });
  await page.goto('/reports');
  const last = FILLER[FILLER.length - 1];
  const button = page.getByRole('button', { name: last.title, exact: true });
  await button.scrollIntoViewIfNeeded();
  expect(await page.evaluate(() => window.scrollY)).toBeGreaterThan(0);

  await button.click();
  const title = formTitle(page, last.title);
  await expect(title).toBeFocused();
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0);
  await expect(title).toBeInViewport();
  await expect(page).toHaveURL(new RegExp(`\\?report=${last.id}$`));
});

test('a report link (?report=) opens its form directly', async ({ page }) => {
  await signIn(page);
  await page.goto(`/reports?report=${SUMMARY.id}`);
  await expect(formTitle(page, SUMMARY.title)).toBeVisible();
  await expect(page.getByText('This report has no parameters.')).toBeVisible();
  await expect(page.getByLabel('PDF')).toBeChecked();
  await expect(page.getByLabel('CSV')).not.toBeChecked();
});

test('each prompt renders by type, with its legacy default', async ({ page }) => {
  await signIn(page);
  await page.goto(`/reports?report=${EXTRACT.id}`);
  await expect(page.getByLabel('Licence Number *')).toHaveValue('');
  await expect(page.getByLabel('Operator *')).toHaveValue('>=');
  await expect(page.getByRole('option', { name: 'Equal To' })).toBeAttached();
  await expect(page.getByLabel('Active Only')).toHaveValue('');
  await expect(page.getByRole('combobox', { name: 'Org Unit *' })).toBeVisible();
  await expect(page.getByLabel('From Date')).toBeVisible();
  // A single-format report offers no format choice.
  await expect(page.getByRole('radio')).toHaveCount(0);
});

test('Run report asks for the required prompts first and sends nothing', async ({ page }) => {
  let posted = false;
  await signIn(page, {
    'POST /v1/results/reports/E2E_EXTRACT': () => {
      posted = true;
      return reply(500);
    },
  });
  await page.goto(`/reports?report=${EXTRACT.id}`);
  await page.getByRole('button', { name: 'Run report' }).click();
  await expect(page.getByText('Org Unit is required.')).toBeVisible();
  await expect(page.getByText('Licence Number is required.')).toBeVisible();
  expect(posted).toBe(false);

  // Filling a prompt clears its message.
  await page.getByLabel('Licence Number *').fill('A12345');
  await expect(page.getByText('Licence Number is required.')).toHaveCount(0);
});

test('Run report sends the prompts, shows a spinner, then downloads the file', async ({ page }) => {
  await signIn(page);
  let body: unknown;
  let release!: () => void;
  const held = new Promise<void>((r) => (release = r));
  // Held open so the running state can be seen; page routes win over the context's mock.
  await page.route('**/api/v1/results/reports/E2E_EXTRACT', async (route) => {
    body = route.request().postDataJSON();
    await held;
    await route.fulfill({
      body: 'a,b\n1,2\n',
      contentType: 'text/csv',
      headers: { 'Content-Disposition': 'attachment; filename="E2E_EXTRACT.csv"' },
    });
  });

  await page.goto(`/reports?report=${EXTRACT.id}`);
  const org = page.getByRole('combobox', { name: 'Org Unit *' });
  await org.click();
  await page.getByRole('option', { name: 'DBB - Beta District' }).click();
  await page.keyboard.press('Escape');
  await page.getByLabel('Licence Number *').fill('A12345');
  await page.getByLabel('Active Only').selectOption('Y');

  await page.getByRole('button', { name: 'Run report' }).click();
  const busy = page.getByRole('button', { name: /Running/ });
  await expect(busy).toBeDisabled();
  await expect(busy).toHaveAttribute('aria-busy', 'true');
  await expect(clearButton(page)).toBeDisabled();

  const download = page.waitForEvent('download');
  release();
  expect((await download).suggestedFilename()).toBe('E2E_EXTRACT.csv');
  await expect(page.getByRole('button', { name: 'Run report' })).toBeEnabled();
  expect(body).toEqual({
    format: 'CSV',
    parameters: {
      P_ORG: ['2'],
      P_FROM: '',
      P_LICENCE: 'A12345',
      P_OP: '>=',
      P_ACTIVE: 'Y',
    },
  });
});

test('the chosen format is sent', async ({ page }) => {
  let body: { format?: string } | undefined;
  await signIn(page, {
    'POST /v1/results/reports/E2E_SUMMARY': (r: Request) => {
      body = r.postDataJSON() as { format?: string };
      return file('a,b\n', 'E2E_SUMMARY.csv', 'text/csv');
    },
  });
  await page.goto(`/reports?report=${SUMMARY.id}`);
  await page.getByLabel('CSV').check({ force: true });
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Run report' }).click();
  expect((await download).suggestedFilename()).toBe('E2E_SUMMARY.csv');
  expect(body?.format).toBe('CSV');
});

test('a prompt the API refuses is shown on its field', async ({ page }) => {
  await signIn(page, {
    'POST /v1/results/reports/E2E_EXTRACT': ruleFailure(
      'From Date must be a valid date in the format YYYY-MM-DD.',
      'P_FROM',
    ),
  });
  await page.goto(`/reports?report=${EXTRACT.id}`);
  await page.getByRole('combobox', { name: 'Org Unit *' }).click();
  await page.getByRole('option', { name: 'DAA - Alpha District' }).click();
  await page.keyboard.press('Escape');
  await page.getByLabel('Licence Number *').fill('A1');
  await page.getByRole('button', { name: 'Run report' }).click();
  await expectFieldError(
    page.getByLabel('From Date'),
    'From Date must be a valid date in the format YYYY-MM-DD.',
  );
  await expect(page.getByRole('button', { name: 'Run report' })).toBeEnabled();
});

test('Clear puts every prompt back to its default', async ({ page }) => {
  await signIn(page);
  await page.goto(`/reports?report=${EXTRACT.id}`);
  await page.getByLabel('Licence Number *').fill('A12345');
  await page.getByLabel('Operator *').selectOption('=');
  await page.getByRole('button', { name: 'Run report' }).click();
  await expect(page.getByText('Org Unit is required.')).toBeVisible();

  await clearButton(page).click();
  await expect(page.getByLabel('Licence Number *')).toHaveValue('');
  await expect(page.getByLabel('Operator *')).toHaveValue('>=');
  await expect(page.getByText('Org Unit is required.')).toHaveCount(0);
});
