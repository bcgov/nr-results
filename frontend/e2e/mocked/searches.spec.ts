import { expect, test, type Locator, type Page, type Request } from '@playwright/test';

import {
  SEARCH_USER,
  codeListApi,
  countCalls,
  nextCall,
  pageParam,
  paged,
  rowsOf,
  rules,
} from '../helpers/fixtures/search';
import type { MockAnswer, MockApi } from '../helpers/mockApi';
import { signInAs } from '../helpers/mockSession';
import { pageHeading } from '../helpers/nav';

/**
 * The search screens against a mocked API (docs/legacy/screens.md "Search and lookup
 * screens"; RESULTS201 and RESULTS520): the criteria form and its defaults, what
 * Search sends, the rows, the empty state, the legacy rule messages, Clear, paging,
 * the row links, and criteria kept for the tab. One user may open every search.
 *
 * Legacy validated search criteria on the server only (each screen's "Client-side
 * validation: None"), and so does this app: the rule messages come from the API's
 * 422, so the tests answer one and check where the screen shows it. Field rules show
 * on the field and in the error snackbar; criteria rules only in the snackbar.
 */

/** A search's mocked answer: a body, or a function of the request (to answer per page). */
type Answer = object | ((request: Request) => MockAnswer);

const open = async (page: Page, path: string, heading: string, api: MockApi) => {
  await signInAs(page.context(), SEARCH_USER, { ...codeListApi, ...api });
  await page.goto(path);
  await expect(pageHeading(page, heading)).toBeVisible();
};

const main = (page: Page) => page.getByRole('main');
const field = (page: Page, label: string) => main(page).getByLabel(label, { exact: true });
const searchButton = (page: Page) =>
  main(page).getByRole('button', { name: 'Search', exact: true });
const clearButton = (page: Page) => main(page).getByRole('button', { name: 'Clear', exact: true });
const rowCount = (page: Page) => main(page).getByText(/rows returned$/);
const emptyState = (page: Page) => main(page).getByText('No records match your search criteria.');
const nextPage = (page: Page) => main(page).getByRole('button', { name: 'Next page' });
const row = (page: Page, text: string) => main(page).getByRole('row').filter({ hasText: text });
/** The error snackbar (NotificationProvider's ToastNotification). */
const snackbar = (page: Page, text: string) => page.getByRole('status').filter({ hasText: text });
const radio = (page: Page, group: string, label: string): Locator =>
  main(page).getByRole('group', { name: group }).getByRole('radio', { name: label, exact: true });

/**
 * A field shows a rule message as its invalid text: Carbon points a text input at it
 * with aria-errormessage, and a select or combo box with aria-describedby.
 */
const expectFieldError = async (input: Locator, message: string) => {
  await expect
    .poll(async () => {
      const id =
        (await input.getAttribute('aria-errormessage')) ??
        (await input.getAttribute('aria-describedby'));
      return id ? input.page().locator(`[id="${id}"]`).textContent() : null;
    })
    .toBe(message);
};

/**
 * Leaves for another screen and comes back, in the same tab: a full load each way,
 * so only what the screen saved in sessionStorage can bring the criteria back.
 */
const leaveAndReturn = async (page: Page, path: string, heading: string) => {
  await page.goto('/search/damage-agents');
  await expect(pageHeading(page, 'Damage Agent Search')).toBeVisible();
  await page.goto(path);
  await expect(pageHeading(page, heading)).toBeVisible();
};

// ---------------------------------------------------------------------------

test.describe('SIL56 Opening search', () => {
  const PATH = '/v1/results/opening-search';
  const DEFAULTS = {
    orgUnitNo: '1002',
    clientNumber: '00000001',
    clientName: 'MADE-UP FORESTS LTD.',
    clientLocked: false,
  };
  const dropdown = (page: Page, label: string) =>
    main(page).getByRole('combobox', { name: label, exact: true });
  const selectDropdown = async (page: Page, label: string, optionLabel: string) => {
    await dropdown(page, label).click();
    await main(page).getByRole('option', { name: optionLabel, exact: true }).click();
  };
  const opening = (id: number, extra: Record<string, unknown> = {}) => ({
    forestFileId: 'A00001',
    cuttingPermitId: '001',
    timberMark: 'MK001',
    cutBlockId: `B${id}`,
    opening: '92B 001 1.2 0001',
    disturbanceGrossArea: 12.5,
    openCategoryCode: 'FTML',
    openingStatusCode: 'APP',
    amendmentInd: 'N',
    openingId: id,
    licenseeOpeningId: `LIC-${id}`,
    ...extra,
  });
  const openingRowCount = (page: Page) => main(page).getByText(/^Total search results:/);
  /** SIL56's own result shape: `messages` are plain strings, plus the client's name. */
  const result = (content: ReturnType<typeof opening>[], extra: Record<string, unknown> = {}) =>
    paged(content, { clientName: 'MADE-UP FORESTS LTD.', size: 10, ...extra });

  const api = (search: Answer): MockApi => ({
    [`GET ${PATH}/defaults`]: DEFAULTS,
    [`POST ${PATH}`]: search,
  });

  test('the criteria form renders with the defaults applied', async ({ page }) => {
    await open(page, '/search/openings', 'Opening search', api(result([])));
    for (const label of [
      'Opening ID',
      'Licence number',
      'Licensee opening ID',
      'Cutting permit',
      'Timber mark',
      'Block',
      'From',
      'To',
      'Include viewable categories',
    ]) {
      await expect(field(page, label), label).toBeVisible();
    }
    for (const label of ['Org unit', 'Status', 'Open category', 'Date type']) {
      await expect(dropdown(page, label), label).toBeVisible();
    }
    await expect(field(page, 'Block Status')).toHaveCount(0);
    await expect(main(page).getByText('Sort By')).toHaveCount(0);
    await expect(field(page, 'From')).toBeDisabled();
    await expect(field(page, 'To')).toBeDisabled();

    // Legacy setDefaults(): the user's org unit and client.
    await expect(dropdown(page, 'Org unit')).toContainText('DBB - Beta Made-up District');
    await expect(main(page).getByRole('combobox', { name: 'Client' })).toHaveValue(
      '00000001 — MADE-UP FORESTS LTD.',
    );
    // Dropdowns from the code lists ("code - description"), with no empty option when unselected.
    await dropdown(page, 'Open category').click();
    await expect(main(page).getByRole('option')).toHaveText(['FTML - Made-up Major Licence']);
    await page.keyboard.press('Escape');

    // Single-select dropdowns clear in one click via the × button without opening the list.
    const orgUnitWrap = main(page)
      .locator('.results-clearable-dropdown')
      .filter({ has: page.getByRole('combobox', { name: 'Org unit', exact: true }) });
    await orgUnitWrap.getByRole('button', { name: 'Clear selection' }).click();
    await expect(dropdown(page, 'Org unit')).toContainText('Choose an option');
    await expect(dropdown(page, 'Org unit')).toHaveAttribute('aria-expanded', 'false');
    await expect(orgUnitWrap.getByRole('button', { name: 'Clear selection' })).toHaveCount(0);
    await expect(rowCount(page)).toHaveCount(0);
  });

  test('Search sends the criteria and lists the rows', async ({ page }) => {
    await open(
      page,
      '/search/openings',
      'Opening search',
      api(
        result([opening(9000001), opening(9000002, { cutBlockId: 'B77' })], {
          messages: ['Opening ID was entered, all other criteria have been ignored.'],
        }),
      ),
    );
    await field(page, 'Opening ID').fill('9000001');
    await field(page, 'Licence number').fill('A00001');
    await selectDropdown(page, 'Open category', 'FTML - Made-up Major Licence');
    await selectDropdown(page, 'Date type', 'Disturbance');
    // Typed dates reach the criteria as YYYY-MM-DD, with or without the dashes.
    await field(page, 'From').fill('2024-01-15');
    await field(page, 'To').fill('20241231');
    await field(page, 'Include viewable categories').check({ force: true });

    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toMatchObject({
      orgUnitNo: '1002',
      clientNumber: '00000001',
      openingId: '9000001',
      forestFileId: 'A00001',
      openCategoryCode: 'FTML',
      dateType: 'Disturbance',
      dateFrom: '2024-01-15',
      dateTo: '2024-12-31',
      includeOtherViewableCategories: true,
    });

    await expect(openingRowCount(page)).toHaveText('Total search results: 2');
    await expect(
      main(page).getByText('Opening ID was entered, all other criteria have been ignored.'),
    ).toHaveCount(0);
    await expect(field(page, 'Licence number')).toHaveValue('A00001');
    await expect(dropdown(page, 'Open category')).toContainText('FTML - Made-up Major Licence');
    await expect(row(page, 'LIC-9000001')).toContainText('92B 001 1.2 0001');
    await expect(row(page, 'LIC-9000001')).toContainText('Approved');
    await expect(row(page, 'LIC-9000001')).toContainText('No');
    await expect(row(page, 'LIC-9000002')).toContainText('B77');
  });

  test('an empty answer shows Total search results: 0 and the empty state, not the server message', async ({
    page,
  }) => {
    await open(
      page,
      '/search/openings',
      'Opening search',
      api(result([], { messages: ['No records found.'] })),
    );
    await field(page, 'Opening ID').fill('9000001');
    await searchButton(page).click();
    await expect(openingRowCount(page)).toHaveText('Total search results: 0');
    await expect(emptyState(page)).toBeVisible();
    await expect(main(page).getByRole('table')).toHaveCount(0);
    await expect(main(page).getByText('No records found.')).toHaveCount(0);
  });

  test('the minimum-criteria error shows in a closable inline notification above the form', async ({
    page,
  }) => {
    await open(page, '/search/openings', 'Opening search', api(result([])));
    await searchButton(page).click();

    const alert = main(page).locator('.cds--inline-notification[role="alert"]');
    await expect(alert).toBeVisible();
    await expect(alert).toContainText('Enter more search criteria');
    await expect(alert).toContainText('Fill in one of the fields listed above.');
    await expect(alert.locator('..')).toBeFocused();
    await expect(
      page.getByRole('status').filter({ hasText: 'Enter more search criteria' }),
    ).toHaveCount(0);
    await expect(rowCount(page)).toHaveCount(0);

    await alert.getByRole('button', { name: /close/i }).click();
    await expect(alert).toHaveCount(0);

    await searchButton(page).click();
    await expect(alert).toBeVisible();
    await field(page, 'Timber mark').fill('M');
    await expect(alert).toHaveCount(0);
  });

  test('date pickers constrain bounds and validate inline on blur and Search', async ({ page }) => {
    await open(page, '/search/openings', 'Opening search', api(result([])));
    await selectDropdown(page, 'Date type', 'Disturbance');

    const from = field(page, 'From');
    const to = field(page, 'To');
    const inlineAlert = main(page).locator('.cds--inline-notification[role="alert"]');
    await expect(main(page).getByText('YYYY-MM-DD', { exact: true })).toHaveCount(0);

    await searchButton(page).click();
    await expectFieldError(from, 'Enter a date.');
    await expectFieldError(to, 'Enter a date.');
    await expect(from).toBeFocused();
    await expect(inlineAlert).toHaveCount(0);

    await from.fill('1899-05-01');
    await from.blur();
    await expectFieldError(from, 'Enter a date between 1900 and 2050.');

    await from.fill('bad-date');
    await from.blur();
    await expectFieldError(from, 'Enter a valid date (YYYY-MM-DD).');

    await from.fill('2024-06-01');
    await to.fill('2024-01-01');
    await to.blur();
    await expectFieldError(to, 'From must be on or before To.');

    await searchButton(page).click();
    await expect(to).toBeFocused();
    await expect(inlineAlert).toHaveCount(0);
  });

  test('a field rule from the API shows on its field without a snackbar', async ({ page }) => {
    await open(
      page,
      '/search/openings',
      'Opening search',
      api(
        rules(
          ['Opening Id must be an integer.', 'openingId'],
          ['Date Type must be entered when Date From is entered.', 'dateType'],
        ),
      ),
    );
    await field(page, 'Opening ID').fill('12x');
    await searchButton(page).click();
    await expectFieldError(field(page, 'Opening ID'), 'Opening Id must be an integer.');
    await expectFieldError(
      dropdown(page, 'Date type'),
      'Date Type must be entered when Date From is entered.',
    );
    await expect(snackbar(page, 'Opening Id must be an integer.')).toHaveCount(0);
    await expect(main(page).locator('.cds--inline-notification[role="alert"]')).toHaveCount(0);
  });

  test('Clear all restores the defaults and drops the results', async ({ page }) => {
    await open(page, '/search/openings', 'Opening search', api(result([opening(9000001)])));
    await selectDropdown(page, 'Org unit', 'DAA - Alpha Made-up District');
    await field(page, 'Opening ID').fill('9000001');
    await searchButton(page).click();
    await expect(openingRowCount(page)).toHaveText('Total search results: 1');

    await main(page).getByRole('button', { name: 'Clear all', exact: true }).click();
    await expect(openingRowCount(page)).toHaveCount(0);
    await expect(field(page, 'Opening ID')).toHaveValue('');
    await expect(dropdown(page, 'Org unit')).toContainText('DBB - Beta Made-up District');
  });

  test('sorting and pagination re-query the backend cleanly', async ({ page }) => {
    await open(
      page,
      '/search/openings',
      'Opening search',
      api((r) => {
        const p = pageParam(r);
        const body = r.postDataJSON() as { sortField?: string; sortDir?: string };
        if (body.sortField === 'openingId') {
          return result([opening(9000099, { licenseeOpeningId: 'SORTED-ID' })], {
            page: Number(p ?? '0'),
            totalElements: 21,
          });
        }
        return p === '1'
          ? result([opening(9000051)], { page: 1, totalElements: 21 })
          : result(
              rowsOf(10, (i) => opening(9000001 + i)),
              { totalElements: 21 },
            );
      }),
    );
    await field(page, 'Opening ID').fill('9000001');
    const firstCall = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    expect(new URL((await firstCall).url()).searchParams.get('size')).toBe('10');
    await expect(openingRowCount(page)).toHaveText('Total search results: 21');

    // Legacy's pager re-ran the searched criteria, not the edited ones (screens.md 0.5).
    await field(page, 'Opening ID').fill('7');
    const page2Call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    const page2Req = await page2Call;
    expect(pageParam(page2Req)).toBe('1');
    expect(page2Req.postDataJSON()).toMatchObject({ openingId: '9000001' });
    await expect(row(page, 'LIC-9000051')).toBeVisible();
    await expect(row(page, 'LIC-9000001')).toHaveCount(0);

    // Clicking a column header sorts on the backend and resets to page 0.
    const sortCall = nextCall(page, 'POST', PATH);
    await main(page)
      .getByRole('button', { name: /Opening ID/ })
      .click();
    const sortReq = await sortCall;
    expect(pageParam(sortReq)).toBe('0');
    expect(sortReq.postDataJSON()).toMatchObject({ sortField: 'openingId', sortDir: 'ASC' });
    await expect(row(page, 'SORTED-ID')).toBeVisible();

    // Changing page size via the Carbon Dropdown resets to page 0 with the selected size.
    const sizeCall = nextCall(page, 'POST', PATH);
    await main(page)
      .getByRole('combobox', { name: /Items per page/i })
      .click();
    await main(page)
      .getByRole('listbox', { name: /Items per page/i })
      .getByRole('option', { name: '20', exact: true })
      .click();
    const sizeReq = await sizeCall;
    expect(pageParam(sizeReq)).toBe('0');
    expect(new URL(sizeReq.url()).searchParams.get('size')).toBe('20');
  });

  test('Details opens the opening on Search > Openings (no History); Event Tracking keeps History', async ({
    page,
  }) => {
    await open(
      page,
      '/search/openings',
      'Opening search',
      api(result([opening(9000001), opening(0, { openingId: null, licenseeOpeningId: 'NOID' })])),
    );
    await field(page, 'Opening ID').fill('9000001');
    await searchButton(page).click();
    // No opening id, no Details.
    await expect(row(page, 'NOID').getByRole('button')).toHaveCount(0);
    await expect(row(page, 'LIC-9000001').getByRole('button', { name: 'History' })).toHaveCount(0);

    await row(page, 'LIC-9000001').getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/openings\/9000001\/inquiry$/);

    await page.goto('/event-tracking/openings');
    await field(page, 'Opening ID').fill('9000001');
    await searchButton(page).click();
    await row(page, 'LIC-9000001').getByRole('button', { name: 'History' }).click();
    await expect(page).toHaveURL(/\/event-tracking\/history\?type=O&openingId=9000001$/);
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await open(page, '/search/openings', 'Opening search', api(result([opening(9000001)])));
    await selectDropdown(page, 'Org unit', 'DAA - Alpha Made-up District');
    await field(page, 'Timber mark').fill('MK001');
    await searchButton(page).click();
    await expect(openingRowCount(page)).toHaveText('Total search results: 1');

    await row(page, 'LIC-9000001').getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/openings\/9000001\/inquiry$/);
    await page.goBack();

    await expect(pageHeading(page, 'Opening search')).toBeVisible();
    await expect(field(page, 'Timber mark')).toHaveValue('MK001');
    // The saved org unit wins over the defaults, which apply to a fresh screen only.
    await expect(dropdown(page, 'Org unit')).toContainText('DAA - Alpha Made-up District');
    await expect(row(page, 'LIC-9000001')).toBeVisible();
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS105 Activity Search', () => {
  const PATH = '/v1/results/activity-search';
  const DEFAULTS = {
    orgUnit: '1001',
    clientNumber: '',
    clientName: '',
    activityStatusInd: 'U',
    resultsInd: 'P',
    sort: 'L',
    clientLocked: false,
  };
  const activity = (atu: number, extra: Record<string, unknown> = {}) => ({
    openingDisp: '92B 001 1.2 0001',
    forestFileId: 'A00001',
    cuttingPermitId: '001',
    timberMark: 'MK001',
    cutBlockId: 'B1',
    activityTreatmentUnitId: atu,
    silvBaseCode: 'PL',
    silvTechniqueCode: 'CP',
    silvMethodCode: 'HAND',
    fiaProjectId: null,
    openCategoryCode: 'FTML',
    openingId: 9000001,
    silvicultureProjectId: null,
    revisionCount: 1,
    projectId: null,
    silvProjectStatusCode: null,
    completionDate: '2024-06-01',
    resultsInd: 'R',
    distAdminZone: 'ZA',
    silvFundSrceCode: 'BCT',
    ...extra,
  });
  const result = (content: ReturnType<typeof activity>[], extra: Record<string, unknown> = {}) =>
    paged(content, { clientName: '', ...extra });
  const api = (search: Answer): MockApi => ({
    [`GET ${PATH}/defaults`]: DEFAULTS,
    [`POST ${PATH}`]: search,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/activities', 'Activity Search', api(search));

  test('the criteria form renders with the defaults applied', async ({ page }) => {
    await go(page, result([]));
    for (const label of [
      'Base',
      'Technique',
      'Method',
      'Project ID',
      'Date Range From (YYYY-MM-DD)',
      'To',
      'Funding Source',
      'Licence No',
      'Opening ID',
      'Licensee Opening ID',
      'Cutting Permit',
      'Timber Mark',
      'Block',
      'Opening Category',
      'Intra-agency No',
      'Include Other Viewable Categories',
    ]) {
      await expect(field(page, label), label).toBeVisible();
    }
    await expect(field(page, 'Org Unit')).toHaveValue('1001');
    await expect(radio(page, 'Activity Status', 'Unassigned')).toBeChecked();
    await expect(radio(page, 'Results Indicator', 'Planned')).toBeChecked();
    await expect(radio(page, 'Sort By', 'Licence Number')).toBeChecked();
    await expect(field(page, 'Base').getByRole('option', { name: 'PL - Planting' })).toHaveCount(1);
  });

  test('Admin Zone lists only the org unit’s zones, and changing the org unit blanks it', async ({
    page,
  }) => {
    // Legacy "Select ORG" refiltered the zones (ResultsCodesManager.getAdminZones()).
    await go(page, result([]));
    await expect(field(page, 'Admin Zone').getByRole('option')).toHaveText(['', 'ZA - Alpha Zone']);
    await field(page, 'Admin Zone').selectOption('ZA');
    await field(page, 'Org Unit').selectOption('1002');
    await expect(field(page, 'Admin Zone')).toHaveValue('');
    await expect(field(page, 'Admin Zone').getByRole('option')).toHaveText(['', 'ZB - Beta Zone']);
  });

  test('Search sends the criteria and lists the rows', async ({ page }) => {
    await go(page, result([activity(5000001), activity(5000002, { silvBaseCode: 'SU' })]));
    await field(page, 'Admin Zone').selectOption('ZA');
    await field(page, 'Base').selectOption('PL');
    await field(page, 'Opening ID').fill('9000001');
    await field(page, 'Project ID').fill('PL2024DAA0001');
    await radio(page, 'Results Indicator', 'Both').check({ force: true });

    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toMatchObject({
      orgUnit: '1001',
      distAdminZone: 'ZA',
      silvBaseCode: 'PL',
      openingId: '9000001',
      projectId: 'PL2024DAA0001',
      activityStatusInd: 'U',
      resultsInd: 'B',
      sort: 'L',
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, '5000001')).toContainText('PL');
    await expect(row(page, '5000002')).toContainText('SU');
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, result([], { messages: [{ kind: 'INFO', text: 'No records found.' }] }));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
    await expect(main(page).getByText('No records found.')).toHaveCount(0);
  });

  test('a field rule from the API shows on its field', async ({ page }) => {
    const message =
      'Only partial piece of the project id provided. Please provide completed sections of project id for a search.';
    await go(page, rules([message, 'projectId']));
    await field(page, 'Project ID').fill('P');
    await searchButton(page).click();
    await expectFieldError(field(page, 'Project ID'), message);
    await expect(snackbar(page, message)).toBeVisible();
    await expect(rowCount(page)).toHaveCount(0);
  });

  test('Clear restores the defaults and drops the results', async ({ page }) => {
    await go(page, result([activity(5000001)]));
    await field(page, 'Opening ID').fill('9000001');
    await radio(page, 'Activity Status', 'Both').check({ force: true });
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');

    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Opening ID')).toHaveValue('');
    await expect(radio(page, 'Activity Status', 'Unassigned')).toBeChecked();
    await expect(field(page, 'Org Unit')).toHaveValue('1001');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? result([activity(5000051)], { page: 1, totalElements: 51 })
        : result(
            rowsOf(50, (i) => activity(5000001 + i)),
            { totalElements: 51 },
          ),
    );
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('51 rows returned');
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, '5000051')).toBeVisible();
  });

  test('Details opens the opening’s activities; criteria survive coming back', async ({ page }) => {
    await go(page, result([activity(5000001)]));
    await field(page, 'Timber Mark').fill('MK001');
    await searchButton(page).click();
    // Legacy Details went to RESULTS315, the opening's activity list.
    await row(page, '5000001').getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/openings\/9000001\/activities$/);

    await page.goBack();
    await expect(field(page, 'Timber Mark')).toHaveValue('MK001');
    await expect(row(page, '5000001')).toBeVisible();
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS110 Standards Unit Search', () => {
  const PATH = '/v1/results/standards-unit-search';
  const DEFAULTS = {
    orgUnitNo: '1002',
    clientNumber: '',
    clientName: '',
    sortBy: 'L',
    clientLocked: false,
  };
  const su = (openingId: number | null, suId: string, extra: Record<string, unknown> = {}) => ({
    forestFileId: 'A00001',
    cuttingPermitId: '001',
    timberMark: 'MK001',
    cutBlockId: 'B1',
    opening: '92B 001 1.2 0001',
    openingNumber: '0001',
    standardsRegimeId: 700001,
    standardsUnitId: suId,
    stockingLayerCode: 'I',
    netArea: 10.5,
    regenDelayOffsetYrs: 3,
    freeGrowingEarlyOffsetYrs: 8,
    freeGrowingLateOffsetYrs: 12,
    targetStocking: 1200,
    minStockingStandard: 700,
    preferredSpecies: 'FDI',
    openCategoryCode: 'FTML',
    openingId,
    ...extra,
  });
  const result = (content: ReturnType<typeof su>[], extra: Record<string, unknown> = {}) =>
    paged(content, { clientName: '', ...extra });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/standards-units', 'Standards Unit Search', {
      [`GET ${PATH}/defaults`]: DEFAULTS,
      [`POST ${PATH}`]: search,
    });

  test('the criteria form renders with the defaults applied', async ({ page }) => {
    await go(page, result([]));
    for (const label of [
      'License No',
      'Opening ID',
      'Licensee Opening ID',
      'Cutting Permit',
      'Timber Mark',
      'Block',
      'Opening Category',
      'Standards ID',
      'Date Type',
      'From (YYYY-MM-DD)',
      'To',
      'BGC Zone',
      'BGC Subzone',
      'Variant',
      'Phase',
      'Site Series',
      'Site Phase',
      'Seral',
      'Include Other Viewable Categories',
    ]) {
      await expect(field(page, label), label).toBeVisible();
    }
    await expect(field(page, 'Org Unit')).toHaveValue('1002');
    await expect(radio(page, 'Sort By', 'Licence Number')).toBeChecked();
  });

  test('Search sends the criteria and lists the rows', async ({ page }) => {
    await go(page, result([su(9000001, 'A'), su(9000001, 'B', { stockingLayerCode: 'S' })]));
    await field(page, 'Opening ID').fill('9000001');
    await field(page, 'Standards ID').fill('700001');
    await field(page, 'Date Type').selectOption('Regen Delay');
    await field(page, 'BGC Zone').fill('IDF');
    await field(page, 'BGC Subzone').fill('dk');

    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toMatchObject({
      orgUnitNo: '1002',
      openingId: '9000001',
      standardsId: '700001',
      dateType: 'RD',
      bgcZoneCode: 'IDF',
      bgcSubzoneCode: 'dk',
      sortBy: 'L',
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(main(page).getByRole('row')).toHaveCount(3);
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, result([]));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('rule failures from the API: criteria in the snackbar, BEC on its field', async ({
    page,
  }) => {
    const criteria =
      'At least one of Opening, Licence No, Timber Mark, Date Type & Date Range, Opening ID or Licensee Opening ID must be entered.';
    const bec = 'The BGC data must be entered in a left to right fashion.';
    await go(page, rules([criteria], [bec, 'bgcZoneCode']));
    await field(page, 'Variant').fill('1');
    await searchButton(page).click();
    await expect(snackbar(page, criteria)).toBeVisible();
    await expect(snackbar(page, bec)).toBeVisible();
    await expectFieldError(field(page, 'BGC Zone'), bec);
  });

  test('Clear restores the defaults and drops the results', async ({ page }) => {
    await go(page, result([su(9000001, 'A')]));
    await field(page, 'Org Unit').selectOption('1001');
    await field(page, 'BGC Zone').fill('IDF');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');

    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'BGC Zone')).toHaveValue('');
    await expect(field(page, 'Org Unit')).toHaveValue('1002');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? result([su(9000099, 'Z', { cutBlockId: 'BPAGE2' })], { page: 1, totalElements: 51 })
        : result(
            rowsOf(50, (i) => su(9000001 + i, 'A')),
            { totalElements: 51 },
          ),
    );
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, 'BPAGE2')).toBeVisible();
    await expect(main(page).getByRole('row')).toHaveCount(2);
  });

  test('Details opens the opening’s stocking standards at the SU; criteria survive', async ({
    page,
  }) => {
    await go(page, result([su(9000001, 'A 1'), su(null, 'N')]));
    await field(page, 'Timber Mark').fill('MK001');
    await searchButton(page).click();
    // No opening id, no Details.
    await expect(main(page).getByRole('button', { name: 'Details' })).toHaveCount(1);
    // Legacy Details: RESULTS310 with the row's SU label in the bucket.
    await main(page).getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/openings\/9000001\/stocking-standards\?su=A%201$/);

    await page.goBack();
    await expect(field(page, 'Timber Mark')).toHaveValue('MK001');
    await expect(rowCount(page)).toHaveText('2 rows returned');
  });
});

// ---------------------------------------------------------------------------

test.describe('SIL21 Client Search', () => {
  const PATH = '/v1/results/client-search';
  const client = (n: string, locn: string, extra: Record<string, unknown> = {}) => ({
    clientNumber: n,
    clientAcronym: 'MADEUP',
    displayClientNumber: n,
    clientName: 'MADE-UP FORESTS LTD.',
    legalFirstName: null,
    legalMiddleName: null,
    displayName: 'MADE-UP FORESTS LTD.',
    clientLocnCode: locn,
    clientLocnName: `Office ${locn}`,
    city: 'NOWHERE',
    clientStatusCode: 'ACT',
    ...extra,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/clients', 'Client Search', { [`POST ${PATH}`]: search });

  test('the criteria form renders empty', async ({ page }) => {
    await go(page, paged([]));
    for (const label of [
      'Client Acronym',
      'Client Number',
      'Last Name',
      'First Name',
      'Middle Name',
    ]) {
      await expect(field(page, label), label).toHaveValue('');
    }
  });

  test('Search sends the criteria and lists the rows', async ({ page }) => {
    await go(page, paged([client('00000001', '00'), client('00000001', '01')]));
    await field(page, 'Client Acronym').fill('MADEUP');
    await field(page, 'Last Name').fill('MADE-UP');
    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toEqual({
      clientAcronym: 'MADEUP',
      clientNumber: '',
      clientName: 'MADE-UP',
      legalFirstName: '',
      legalMiddleName: '',
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'Office 01')).toContainText('00000001');
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await field(page, 'Client Number').fill('99999999');
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('rule failures from the API: at least one criterion, and a numeric client number', async ({
    page,
  }) => {
    const none =
      'At least 1 of Client Acronym, Client Number, Last Name, First Name or Middle Name must be entered.';
    await go(page, (r) =>
      (r.postDataJSON() as { clientNumber: string }).clientNumber
        ? rules(['Client Number must be an integer.', 'clientNumber'])
        : rules([none]),
    );
    await searchButton(page).click();
    await expect(snackbar(page, none)).toBeVisible();

    await field(page, 'Client Number').fill('ABC');
    await searchButton(page).click();
    await expectFieldError(field(page, 'Client Number'), 'Client Number must be an integer.');
  });

  test('Clear empties the criteria and drops the results', async ({ page }) => {
    await go(page, paged([client('00000001', '00')]));
    await field(page, 'Client Acronym').fill('MADEUP');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Client Acronym')).toHaveValue('');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? paged([client('00000051', '00')], { page: 1, totalElements: 51 })
        : paged(
            rowsOf(50, (i) => client(String(i + 1).padStart(8, '0'), '00')),
            { totalElements: 51 },
          ),
    );
    await field(page, 'Last Name').fill('MADE-UP');
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('1');
    expect(request.postDataJSON()).toMatchObject({ clientName: 'MADE-UP' });
    await expect(row(page, '00000051')).toBeVisible();
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await go(page, paged([client('00000001', '00')]));
    await field(page, 'Client Acronym').fill('MADEUP');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await leaveAndReturn(page, '/search/clients', 'Client Search');
    await expect(field(page, 'Client Acronym')).toHaveValue('MADEUP');
    await expect(rowCount(page)).toHaveText('1 rows returned');
  });
});

// ---------------------------------------------------------------------------

test.describe('SIL52 BGC Zone/Sub Zone Search', () => {
  const PATH = '/v1/results/bgc-search';
  const bgc = (zone: string, series: string) => ({
    bgcZoneCode: zone,
    bgcSubzoneCode: 'dk',
    bgcVariant: '1',
    bgcPhase: '',
    becSiteSeriesCd: series,
    becSiteSeriesPhaseCd: '',
    becSeral: '',
    siteSeriesDesc: `Made-up series ${series}`,
  });
  const BEC_LABELS = [
    'BGC Zone',
    'BGC Subzone',
    'Variant',
    'Phase',
    'Site Series',
    'Site Phase',
    'Seral',
  ];
  const go = (page: Page, search: Answer) =>
    open(page, '/search/bgc', 'BGC Zone/Sub Zone Search', { [`POST ${PATH}`]: search });

  test('the criteria form renders the seven BEC fields empty', async ({ page }) => {
    await go(page, paged([]));
    for (const label of BEC_LABELS) await expect(field(page, label), label).toHaveValue('');
  });

  test('Search sends the criteria and lists the rows', async ({ page }) => {
    await go(page, paged([bgc('IDF', '01'), bgc('IDF', '02')]));
    await field(page, 'BGC Zone').fill('IDF');
    await field(page, 'BGC Subzone').fill('dk');
    await field(page, 'Variant').fill('1');
    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toEqual({
      bgcZoneCode: 'IDF',
      bgcSubzoneCode: 'dk',
      bgcVariant: '1',
      bgcPhase: '',
      becSiteSeriesCd: '',
      becSiteSeriesPhaseCd: '',
      becSeral: '',
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'Made-up series 02')).toContainText('IDF');
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('a field rule from the API shows on its field', async ({ page }) => {
    const message = 'The BGC data must be entered in a left to right fashion.';
    await go(page, rules([message, 'bgcZoneCode']));
    await field(page, 'Variant').fill('1');
    await searchButton(page).click();
    await expectFieldError(field(page, 'BGC Zone'), message);
    await expect(snackbar(page, message)).toBeVisible();
  });

  test('Clear empties the criteria and drops the results', async ({ page }) => {
    await go(page, paged([bgc('IDF', '01')]));
    await field(page, 'BGC Zone').fill('IDF');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'BGC Zone')).toHaveValue('');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? paged([bgc('IDF', '51')], { page: 1, totalElements: 51 })
        : paged(
            rowsOf(50, (i) => bgc('IDF', String(i + 1))),
            { totalElements: 51 },
          ),
    );
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, 'Made-up series 51')).toBeVisible();
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await go(page, paged([bgc('IDF', '01')]));
    await field(page, 'BGC Zone').fill('IDF');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await leaveAndReturn(page, '/search/bgc', 'BGC Zone/Sub Zone Search');
    await expect(field(page, 'BGC Zone')).toHaveValue('IDF');
    await expect(rowCount(page)).toHaveText('1 rows returned');
  });
});

// ---------------------------------------------------------------------------

test.describe('SIL67 Activity Code Search', () => {
  const PATH = '/v1/results/activity-code-search';
  const xref = (technique: string, method: string) => ({
    silvBaseCode: 'PL',
    silvTechniqueCode: technique,
    silvMethodCode: method,
    silvActivityMeasurementCode: 'HA',
    description: `Planting/${technique}/${method}`,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/activity-codes', 'Activity Code Search', { [`POST ${PATH}`]: search });

  test('the criteria form renders Base from its code list, blank', async ({ page }) => {
    await go(page, paged([]));
    await expect(field(page, 'Base')).toHaveValue('');
    await expect(field(page, 'Base').getByRole('option')).toHaveText([
      '',
      'PL - Planting',
      'SU - Survey',
    ]);
  });

  test('Search sends the base and lists its combinations', async ({ page }) => {
    await go(page, paged([xref('CP', 'HAND'), xref('BR', 'HAND')]));
    await field(page, 'Base').selectOption('PL');
    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toEqual({ silvBaseCode: 'PL' });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'Planting/BR/HAND')).toBeVisible();
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await field(page, 'Base').selectOption('SU');
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('"Base is mandatory." from the API shows on Base', async ({ page }) => {
    await go(page, rules(['Base is mandatory.', 'silvBaseCode']));
    await searchButton(page).click();
    await expectFieldError(field(page, 'Base'), 'Base is mandatory.');
    await expect(snackbar(page, 'Base is mandatory.')).toBeVisible();
  });

  test('Clear blanks the base and drops the results', async ({ page }) => {
    await go(page, paged([xref('CP', 'HAND')]));
    await field(page, 'Base').selectOption('PL');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Base')).toHaveValue('');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? paged([xref('LAST', 'HAND')], { page: 1, totalElements: 51 })
        : paged(
            rowsOf(50, (i) => xref(`T${i}`, 'HAND')),
            { totalElements: 51 },
          ),
    );
    await field(page, 'Base').selectOption('PL');
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('1');
    expect(request.postDataJSON()).toEqual({ silvBaseCode: 'PL' });
    await expect(row(page, 'Planting/LAST/HAND')).toBeVisible();
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await go(page, paged([xref('CP', 'HAND')]));
    await field(page, 'Base').selectOption('PL');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await leaveAndReturn(page, '/search/activity-codes', 'Activity Code Search');
    await expect(field(page, 'Base')).toHaveValue('PL');
    await expect(rowCount(page)).toHaveText('1 rows returned');
  });
});

// ---------------------------------------------------------------------------

test.describe('SIL35 Silviculture System Search', () => {
  const PATH = '/v1/results/silviculture-system-search';
  const system = (code: string) => ({
    silvSystemCode: code,
    silvSystemVariantCode: null,
    silvCutPhaseCode: 'REG',
    description: `Made-up system ${code}`,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/silviculture-systems', 'Silviculture System Search', {
      [`GET ${PATH}`]: search,
    });

  test('the list loads on entry, with no criteria', async ({ page }) => {
    const call = nextCall(page, 'GET', PATH);
    await go(page, paged([system('CCRES'), system('SELEC')]));
    expect(pageParam(await call)).toBe('0');
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'Made-up system SELEC')).toContainText('REG');
    // SIL35 has no criteria, so no Search or Clear.
    await expect(searchButton(page)).toHaveCount(0);
    await expect(clearButton(page)).toHaveCount(0);
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await expect(emptyState(page)).toBeVisible();
  });

  test('a failure from the API shows in the snackbar', async ({ page }) => {
    await go(page, rules(['The search could not be completed now.']));
    await expect(snackbar(page, 'The search could not be completed now.')).toBeVisible();
    await expect(rowCount(page)).toHaveCount(0);
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? paged([system('LAST')], { page: 1, totalElements: 51 })
        : paged(
            rowsOf(50, (i) => system(`S${i}`)),
            { totalElements: 51 },
          ),
    );
    await expect(rowCount(page)).toHaveText('51 rows returned');
    const call = nextCall(page, 'GET', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, 'Made-up system LAST')).toBeVisible();
  });

  test('the list is loaded again each time the screen is shown', async ({ page }) => {
    // Legacy reloaded it on every visit; nothing is kept for the tab.
    const calls = countCalls(page, 'GET', PATH);
    await go(page, paged([system('CCRES')]));
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await leaveAndReturn(page, '/search/silviculture-systems', 'Silviculture System Search');
    await expect(rowCount(page)).toHaveText('1 rows returned');
    expect(calls.count).toBe(2);
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS120 Objective Search', () => {
  const PATH = '/v1/results/objective-search';
  const objective = (base: string, obj: string) => ({
    silvBaseCode: base,
    silvObjectiveCode: obj,
    description: `Made-up ${base} / objective ${obj}`,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/objectives', 'Objective Search', { [`POST ${PATH}`]: search });

  test('Base lists the codes as code-description, a lapsed one starred', async ({ page }) => {
    await go(page, paged([]));
    await expect(field(page, 'Base')).toHaveValue('');
    // Legacy ExtCodeBean.getExtCodeDescription().
    await expect(field(page, 'Base').getByRole('option')).toHaveText([
      '',
      'PL-Planting',
      'SU-Survey',
      '*XX-Retired Base',
    ]);
  });

  test('Search sends the base and lists the objectives; a blank base lists all', async ({
    page,
  }) => {
    await go(page, paged([objective('PL', 'A'), objective('SU', 'B')]));
    // No criteria rule: legacy 120 had no validation.
    let call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    expect((await call).postDataJSON()).toEqual({ silvBaseCode: '' });
    await expect(rowCount(page)).toHaveText('2 rows returned');

    await field(page, 'Base').selectOption('PL');
    call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toEqual({ silvBaseCode: 'PL' });
    await expect(row(page, 'Made-up SU / objective B')).toBeVisible();
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('a failure from the API shows in the snackbar', async ({ page }) => {
    await go(page, rules(['Base is not valid.', 'silvBaseCode']));
    await searchButton(page).click();
    await expect(snackbar(page, 'Base is not valid.')).toBeVisible();
  });

  test('Clear blanks the base and drops the results', async ({ page }) => {
    await go(page, paged([objective('PL', 'A')]));
    await field(page, 'Base').selectOption('PL');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Base')).toHaveValue('');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? paged([objective('SU', 'LAST')], { page: 1, totalElements: 51 })
        : paged(
            rowsOf(50, (i) => objective('PL', `O${i}`)),
            { totalElements: 51 },
          ),
    );
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, 'Made-up SU / objective LAST')).toBeVisible();
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await go(page, paged([objective('SU', 'A')]));
    await field(page, 'Base').selectOption('SU');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await leaveAndReturn(page, '/search/objectives', 'Objective Search');
    await expect(field(page, 'Base')).toHaveValue('SU');
    await expect(rowCount(page)).toHaveText('1 rows returned');
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS125 Damage Agent Search', () => {
  const PATH = '/v1/results/damage-agent-search';
  const agent = (code: string) => ({
    silvDamageAgentCode: code,
    description: `${code} - Made-up agent ${code}`,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/search/damage-agents', 'Damage Agent Search', { [`POST ${PATH}`]: search });

  test('the criteria form renders empty', async ({ page }) => {
    await go(page, paged([]));
    await expect(field(page, 'Damage Agent Code')).toHaveValue('');
    await expect(field(page, 'Damage Agent Name')).toHaveValue('');
  });

  test('Search sends the criteria and lists the agents', async ({ page }) => {
    await go(page, paged([agent('DBF'), agent('DBS')]));
    await field(page, 'Damage Agent Code').fill('DB');
    await field(page, 'Damage Agent Name').fill('agent');
    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toEqual({ damageAgentCode: 'DB', description: 'agent' });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'DBS - Made-up agent DBS')).toBeVisible();
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('a failure from the API shows in the snackbar', async ({ page }) => {
    await go(page, rules(['Damage Agent Code is not valid.']));
    await searchButton(page).click();
    await expect(snackbar(page, 'Damage Agent Code is not valid.')).toBeVisible();
  });

  test('Clear empties the criteria and drops the results', async ({ page }) => {
    await go(page, paged([agent('DBF')]));
    await field(page, 'Damage Agent Code').fill('DB');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Damage Agent Code')).toHaveValue('');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? paged([agent('ZZZ')], { page: 1, totalElements: 51 })
        : paged(
            rowsOf(50, (i) => agent(`A${i}`)),
            { totalElements: 51 },
          ),
    );
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, 'ZZZ - Made-up agent ZZZ')).toBeVisible();
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await go(page, paged([agent('DBF')]));
    await field(page, 'Damage Agent Code').fill('DBF');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    // Away to another search (not this one, which leaveAndReturn passes through).
    await page.goto('/search/clients');
    await expect(pageHeading(page, 'Client Search')).toBeVisible();
    await page.goto('/search/damage-agents');
    await expect(field(page, 'Damage Agent Code')).toHaveValue('DBF');
    await expect(rowCount(page)).toHaveText('1 rows returned');
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS501 Standards Search', () => {
  const PATH = '/v1/results/standards-search';
  const DEFAULTS = {
    orgUnitNo: '1002',
    clientNumber: '00000001',
    clientName: 'MADE-UP FORESTS LTD.',
  };
  const regime = (id: number, extra: Record<string, unknown> = {}) => ({
    standardsRegimeId: id,
    standardsRegimeName: `Made-up regime ${id}`,
    fspId: null,
    defaultInd: 'N',
    standardsObjective: 'Timber',
    bgc: 'IDF dk 1',
    clientNumber: '00000001',
    statusDescription: 'Approved',
    expiryDate: null,
    fspIdList: '',
    fspLinks: [],
    detailsReadOnly: true,
    ...extra,
  });
  const result = (content: ReturnType<typeof regime>[], extra: Record<string, unknown> = {}) =>
    paged(content, { clientNumber: '00000001', clientName: 'MADE-UP FORESTS LTD.', ...extra });
  const go = (page: Page, search: Answer, defaults: object = DEFAULTS) =>
    open(page, '/search/standards', 'Standards Search', {
      [`GET ${PATH}/defaults`]: defaults,
      [`POST ${PATH}`]: search,
    });
  /**
   * Defaults that change nothing, for tests about the search itself rather than the
   * defaults.
   */
  const NO_DEFAULTS = { orgUnitNo: '', clientNumber: '', clientName: '' };

  test('the criteria form renders its fields and code lists', async ({ page }) => {
    await go(page, result([]));
    for (const label of [
      'Standards ID',
      'Name',
      'FSP ID',
      'Default Standards Indicator',
      'Objective',
      'Geographic',
      'Preferred Species',
      'Acceptable Species',
      'Regime Status',
      'BGC Zone',
      'Seral',
    ]) {
      await expect(field(page, label), label).toBeVisible();
    }
    await expect(field(page, 'Preferred Species').getByRole('option')).toHaveText([
      '',
      'FDI - Interior Douglas-fir',
      'PLI - Pine',
    ]);
  });

  // Legacy setDefaultValues. The screen once dropped these when its own first save of
  // the criteria re-ran the defaults effect (hadSavedState is now read once on mount).
  test('a fresh screen gets the user’s org unit and client', async ({ page }) => {
    await go(page, result([]));
    // Legacy setDefaultValues: the user's org unit and client.
    await expect(field(page, 'Org Unit')).toHaveValue('1002');
    await expect(main(page).getByRole('combobox', { name: 'Client' })).toHaveValue(
      '00000001 — MADE-UP FORESTS LTD.',
    );
  });

  test('Search sends the criteria and lists the regimes', async ({ page }) => {
    await go(page, result([regime(700001, { defaultInd: 'Y' }), regime(700002)]), NO_DEFAULTS);
    await field(page, 'Org Unit').selectOption('1002');
    await field(page, 'Standards ID').fill('700001');
    await field(page, 'Default Standards Indicator').selectOption('Y');
    await field(page, 'Preferred Species').selectOption('FDI');
    await field(page, 'Regime Status').selectOption('APP');
    await field(page, 'BGC Zone').fill('IDF');
    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toMatchObject({
      orgUnitNo: '1002',
      standardsRegimeId: '700001',
      defaultInd: 'Y',
      preferredSpecies: 'FDI',
      standardsRegimeStatusCode: 'APP',
      bgcZoneCode: 'IDF',
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    // The default regime is starred, with the legacy note above the grid.
    await expect(row(page, 'Made-up regime 700001')).toContainText('700001 (*)');
    await expect(main(page).getByText('Note: (*) = Default Standards ID')).toBeVisible();
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, result([]));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
    await expect(main(page).getByText('Note: (*) = Default Standards ID')).toHaveCount(0);
  });

  test('rule failures from the API: criteria in the snackbar, client on its field', async ({
    page,
  }) => {
    const none = 'At least one search criteria is required for this search.';
    const client = 'Client Number not found for Client Location.';
    await go(page, rules([none], [client, 'clientNumber']));
    await searchButton(page).click();
    await expect(snackbar(page, none)).toBeVisible();
    await expectFieldError(main(page).getByRole('combobox', { name: 'Client' }), client);
  });

  test('Clear restores the defaults and drops the results', async ({ page }) => {
    await go(page, result([regime(700001)]));
    await field(page, 'Org Unit').selectOption('1001');
    await field(page, 'Name').fill('Made-up');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Name')).toHaveValue('');
    await expect(field(page, 'Org Unit')).toHaveValue('1002');
  });

  test('page 2 sends page=1', async ({ page }) => {
    await go(page, (r) =>
      pageParam(r) === '1'
        ? result([regime(700051)], { page: 1, totalElements: 51 })
        : result(
            rowsOf(50, (i) => regime(700001 + i)),
            { totalElements: 51 },
          ),
    );
    await searchButton(page).click();
    const call = nextCall(page, 'POST', PATH);
    await nextPage(page).click();
    expect(pageParam(await call)).toBe('1');
    await expect(row(page, 'Made-up regime 700051')).toBeVisible();
  });

  test('Details opens the read-only view or the editor; History and Add New', async ({ page }) => {
    await go(
      page,
      result([
        regime(700001),
        regime(700002, { detailsReadOnly: false, statusDescription: 'Draft' }),
      ]),
    );
    await field(page, 'Name').fill('Made-up');
    await searchButton(page).click();
    // Legacy: an FSP-linked or non-Draft regime opened RESULTS205, a Draft one RESULTS505.
    await row(page, 'Made-up regime 700001').getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/standards\/700001\/review$/);
    await page.goBack();
    await row(page, 'Made-up regime 700002').getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/standards\/700002$/);
    await page.goBack();
    await row(page, 'Made-up regime 700002').getByRole('button', { name: 'History' }).click();
    await expect(page).toHaveURL(/\/event-tracking\/history\?type=S&standardsId=700002$/);

    // The criteria were kept through each round trip.
    await page.goBack();
    await expect(field(page, 'Name')).toHaveValue('Made-up');
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await main(page).getByRole('button', { name: 'Add New' }).click();
    await expect(page).toHaveURL(/\/standards\/new$/);
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS201 Inbox Search', () => {
  const PATH = '/v1/results/inbox';
  const DEFAULTS = {
    orgUnitNo: '1002',
    clientNumber: '',
    clientName: '',
    sortBy: 'S',
    clientLocked: false,
  };
  const NO_ACTIONS = {
    submitVisible: false,
    submitEnabled: false,
    acceptVisible: false,
    acceptEnabled: false,
    approveVisible: false,
    approveEnabled: false,
    preApproveVisible: false,
    preApproveEnabled: false,
    notApproveVisible: false,
    notApproveEnabled: false,
    deleteVisible: false,
    deleteEnabled: false,
    approveCheckboxVisible: false,
    approveCheckboxEnabled: false,
    detailsEnabled: true,
    historyEnabled: true,
  };
  const item = (
    inboxType: string,
    openingId: number | null,
    extra: Record<string, unknown> = {},
  ) => ({
    adminDistrictNo: '1002',
    inboxType,
    clientDesc: '00000001 00',
    openingId,
    amendmentNumber: null,
    reliefApplicationId: null,
    amalgamationId: null,
    ripId: '',
    previewCommentInd: null,
    licence: 'A00001',
    cp: '001',
    tm: `TM${openingId ?? ''}`,
    cb: 'B1',
    status: 'DFT',
    submit: '2024-05-01',
    standardsId: '',
    multiSsuInd: 'N',
    openingNumber: '0001',
    submittedByUserid: 'IDIR\\MADEUP',
    opRevisionCount: 1,
    actions: NO_ACTIONS,
    ...extra,
  });
  const result = (rows: ReturnType<typeof item>[], extra: Record<string, unknown> = {}) => ({
    rows,
    bulkApproveVisible: false,
    approveSelectedEnabled: false,
    clientName: '',
    messages: [],
    ...extra,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/inbox', 'Inbox Search', {
      [`GET ${PATH}/defaults`]: DEFAULTS,
      [`POST ${PATH}/search`]: search,
    });

  test('the criteria form renders with the defaults applied', async ({ page }) => {
    await go(page, result([]));
    for (const label of [
      'Opening Id',
      'Licensee Opening Id',
      'Licence No',
      'CP',
      'Timber Mark',
      'Cut Block',
      'Status',
      'XML File Name',
      'Standards ID',
      'Pre-Approved',
    ]) {
      await expect(field(page, label), label).toBeVisible();
    }
    await expect(field(page, 'Org Unit')).toHaveValue('1002');
    await expect(radio(page, 'Sort By', 'Submitted Date')).toBeChecked();
    // The legacy hard-coded statuses, without APP.
    await expect(field(page, 'Status').getByRole('option')).toHaveText([
      '',
      'AMG Amalgamate',
      'AMD Amended',
      'DFT Draft',
      'SUB Submitted',
      'RELIEF Relief',
    ]);
  });

  test('Search sends the criteria and lists the items', async ({ page }) => {
    await go(page, result([item('Opening', 9000001), item('Amendment', 9000002)]));
    await field(page, 'Opening Id').fill('9000001');
    await field(page, 'Status').selectOption('DFT');
    await field(page, 'Pre-Approved').check({ force: true });
    const call = nextCall(page, 'POST', `${PATH}/search`);
    await searchButton(page).click();
    const request = await call;
    // The inbox answers every row at once; it pages in the browser.
    expect(pageParam(request)).toBeNull();
    expect(request.postDataJSON()).toMatchObject({
      orgUnitNo: '1002',
      openingId: '9000001',
      statusCode: 'DFT',
      sortBy: 'S',
      preapproved: true,
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'TM9000002')).toContainText('Amendment');
  });

  test('an empty answer shows the empty state, not the server message', async ({ page }) => {
    await go(page, result([], { messages: [{ kind: 'INFO', text: 'No records found.' }] }));
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
    await expect(main(page).getByText('No records found.')).toHaveCount(0);
  });

  test('rule failures from the API: criteria in the snackbar, status on its field', async ({
    page,
  }) => {
    const criteria =
      'At least one of Org Unit, Opening, Opening Id, Standards ID or Client must be entered.';
    const status =
      'Openings of status APP are not viewable on this screen please select another status.';
    await go(page, rules([criteria], [status, 'statusCode']));
    await searchButton(page).click();
    await expect(snackbar(page, criteria)).toBeVisible();
    await expectFieldError(field(page, 'Status'), status);
  });

  test('Clear restores the defaults and drops the results', async ({ page }) => {
    await go(page, result([item('Opening', 9000001)]));
    await field(page, 'Org Unit').selectOption('1001');
    await field(page, 'Timber Mark').fill('TM1');
    await radio(page, 'Sort By', 'Type').check({ force: true });
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await clearButton(page).click();
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Timber Mark')).toHaveValue('');
    await expect(field(page, 'Org Unit')).toHaveValue('1002');
    await expect(radio(page, 'Sort By', 'Submitted Date')).toBeChecked();
  });

  test('pages of 100 turn in the browser, without another search', async ({ page }) => {
    await go(page, result(rowsOf(101, (i) => item('Opening', 9000001 + i))));
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('101 rows returned');
    await expect(main(page).getByRole('row')).toHaveCount(101);

    const searches = countCalls(page, 'POST', `${PATH}/search`);
    await nextPage(page).click();
    await expect(row(page, 'TM9000101')).toBeVisible();
    await expect(main(page).getByRole('row')).toHaveCount(2);
    expect(searches.count).toBe(0);
  });

  test('Details and the Type link go where legacy sent each item type', async ({ page }) => {
    await go(
      page,
      result([
        item('Opening', 9000001),
        item('Amendment', 9000002, { status: 'SUB' }),
        item('Standards', null, { status: 'SUB', standardsId: '700001', tm: 'TMSTD' }),
        // An approved opening has no details screen in the inbox.
        item('Opening', 9000004, { status: 'APP' }),
      ]),
    );
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('4 rows returned');
    await expect(row(page, 'TM9000004').getByRole('button', { name: 'Details' })).toBeDisabled();

    const details = async (text: string, url: RegExp) => {
      await row(page, text).getByRole('button', { name: 'Details' }).click();
      await expect(page).toHaveURL(url);
      await page.goBack();
      await expect(rowCount(page)).toHaveText('4 rows returned');
    };
    await details('TM9000001', /\/openings\/9000001\/inquiry$/);
    await details('TM9000002', /\/openings\/9000002\/stocking-standards$/);
    await details('TMSTD', /\/inbox\/standards\/700001$/);

    // Type link: RESULTS610 for the opening, or for the regime on a standards row.
    await row(page, 'TM9000002').getByRole('link', { name: 'Amendment' }).click();
    await expect(page).toHaveURL(/\/event-tracking\/history\?type=O&openingId=9000002$/);
    await page.goBack();
    await row(page, 'TMSTD').getByRole('link', { name: 'Standards' }).click();
    await expect(page).toHaveURL(/\/event-tracking\/history\?type=S&standardsId=700001$/);
  });

  test('criteria and rows survive leaving the screen and coming back', async ({ page }) => {
    await go(page, result([item('Opening', 9000001)]));
    await field(page, 'Org Unit').selectOption('1001');
    await field(page, 'XML File Name').fill('made-up.xml');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await leaveAndReturn(page, '/inbox', 'Inbox Search');
    await expect(field(page, 'XML File Name')).toHaveValue('made-up.xml');
    await expect(field(page, 'Org Unit')).toHaveValue('1001');
    await expect(row(page, 'TM9000001')).toBeVisible();
  });
});

// ---------------------------------------------------------------------------

test.describe('RESULTS520 Projects Search', () => {
  const PATH = '/v1/results/projects/search';
  const DEFAULTS = { orgUnitNo: '1001', projectStatusCode: 'P' };
  const project = (id: number, extra: Record<string, unknown> = {}) => ({
    silvicultureProjectId: id,
    projectId: `PL2024DAA${String(id).slice(-4)}`,
    projectLocation: `Made-up creek ${id}`,
    distAdminZone: 'ZA',
    startDate: '2024-04-01',
    completionDate: '',
    projectStatusCode: 'P',
    clientNumber: '00000001',
    clientName: 'MADE-UP CONTRACTING',
    totalBidPrice: '1500.00',
    ...extra,
  });
  const go = (page: Page, search: Answer) =>
    open(page, '/projects/search', 'Projects Search', {
      [`GET ${PATH}/defaults`]: DEFAULTS,
      [`POST ${PATH}`]: search,
    });

  test('the first entry starts blank, without asking for the defaults', async ({ page }) => {
    // Legacy's setDefaults call on entry was commented out; only Clear applies them.
    const defaults = countCalls(page, 'GET', `${PATH}/defaults`);
    await go(page, paged([]));
    for (const label of [
      'Project Id',
      'Admin Zone',
      'Date type',
      'Date From (YYYY-MM-DD)',
      'Date To (YYYY-MM-DD)',
      'Total Bid From',
      'Total Bid To',
    ]) {
      await expect(field(page, label), label).toBeVisible();
    }
    await expect(main(page).getByRole('combobox', { name: 'Contractor' })).toHaveValue('');
    await expect(field(page, 'Org Unit').getByRole('option')).toHaveCount(3);
    await expect(field(page, 'Org Unit')).toHaveValue('');
    await expect(field(page, 'Project Status')).toHaveValue('');
    await expect(field(page, 'Date type')).toHaveValue('START');
    expect(defaults.count).toBe(0);
  });

  test('Search sends the criteria and lists the projects', async ({ page }) => {
    await go(page, paged([project(8000001), project(8000002)]));
    await field(page, 'Org Unit').selectOption('1001');
    await field(page, 'Admin Zone').selectOption('ZA');
    await field(page, 'Date type').selectOption('COMPLETE');
    await field(page, 'Date From (YYYY-MM-DD)').fill('2024-01-01');
    await field(page, 'Project Status').selectOption('P');
    await field(page, 'Project Type').selectOption('PL');
    await field(page, 'Total Bid From').fill('100');
    const call = nextCall(page, 'POST', PATH);
    await searchButton(page).click();
    const request = await call;
    expect(pageParam(request)).toBe('0');
    expect(request.postDataJSON()).toEqual({
      searchProjectId: '',
      clientNumber: '',
      orgUnitNo: '1001',
      adminZone: 'ZA',
      dateSearchType: 'COMPLETE',
      dateFrom: '2024-01-01',
      dateTo: '',
      projectStatusCode: 'P',
      projectTypeCode: 'PL',
      totalBidPriceFrom: '100',
      totalBidPriceTo: '',
    });
    await expect(rowCount(page)).toHaveText('2 rows returned');
    await expect(row(page, 'Made-up creek 8000002')).toContainText('MADE-UP CONTRACTING');
  });

  test('an empty answer shows the empty state', async ({ page }) => {
    await go(page, paged([]));
    await field(page, 'Project Id').fill('PL2024DAA0001');
    await searchButton(page).click();
    await expect(emptyState(page)).toBeVisible();
  });

  test('rule failures from the API: criteria in the snackbar, bid range on its field', async ({
    page,
  }) => {
    const required =
      'Project ID, Client Number or Org Unit and one other search criteria is mandatory.';
    const bid = 'Total Bid Range To must be greater than or equal to Total Bid Range From.';
    await go(page, (r) =>
      (r.postDataJSON() as { totalBidPriceTo: string }).totalBidPriceTo
        ? rules([bid, 'totalBidPriceTo'])
        : rules([required]),
    );
    await searchButton(page).click();
    await expect(snackbar(page, required)).toBeVisible();

    await field(page, 'Total Bid From').fill('200');
    await field(page, 'Total Bid To').fill('100');
    await searchButton(page).click();
    await expectFieldError(field(page, 'Total Bid To'), bid);
  });

  test('Clear applies the defaults and drops the results', async ({ page }) => {
    await go(page, paged([project(8000001)]));
    await field(page, 'Project Id').fill('PL2024DAA0001');
    await searchButton(page).click();
    await expect(rowCount(page)).toHaveText('1 rows returned');

    const call = nextCall(page, 'GET', `${PATH}/defaults`);
    await clearButton(page).click();
    await call;
    await expect(rowCount(page)).toHaveCount(0);
    await expect(field(page, 'Project Id')).toHaveValue('');
    // A district user's org unit and status Planned.
    await expect(field(page, 'Org Unit')).toHaveValue('1001');
    await expect(field(page, 'Project Status')).toHaveValue('P');
  });

  test('Details opens the project, Add New a new one; criteria survive', async ({ page }) => {
    await go(page, paged([project(8000001)]));
    await field(page, 'Project Id').fill('PL2024DAA0001');
    await searchButton(page).click();
    await row(page, 'Made-up creek 8000001').getByRole('button', { name: 'Details' }).click();
    await expect(page).toHaveURL(/\/projects\/maintain\/8000001$/);

    await page.goBack();
    await expect(field(page, 'Project Id')).toHaveValue('PL2024DAA0001');
    await expect(rowCount(page)).toHaveText('1 rows returned');
    await main(page).getByRole('button', { name: 'Add New' }).click();
    await expect(page).toHaveURL(/\/projects\/maintain\/new$/);
  });
});
