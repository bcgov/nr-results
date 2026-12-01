import { E2E } from '../helpers/env';
import { resolveOpeningId } from '../helpers/opening';
import {
  enterOrSkip,
  ensureSelected,
  expect,
  expectNoErrors,
  expectSearchOutcome,
  firstEnabled,
  hasRows,
  heading,
  note,
  runSearch,
  test,
  type Page,
} from '../helpers/smoke';

/**
 * Read-only smoke of every Search menu screen (docs/legacy/screens.md: SIL56,
 * RESULTS105/110/120/125/501, SIL21/35/52/67) and RESULTS520 Projects Search.
 * Each test: the menu offers the screen (else the forbidden page shows), the
 * heading renders, a search with valid minimum criteria returns rows or
 * "No records found." without an error notification, and where a row offers
 * Details, the details screen opens.
 */

interface SearchCase {
  name: string;
  menuId: string;
  path: string;
  heading: string;
  needsOpening?: boolean;
  /** Fill the minimum criteria (the legacy searchCriteria rule) and search. */
  search: (page: Page, openingId: string) => Promise<void>;
  /** After a search with rows: open a details screen and assert it. */
  details?: (page: Page) => Promise<void>;
}

const CASES: SearchCase[] = [
  {
    name: 'SIL56 Opening Tenure Search',
    menuId: 'opening-search',
    path: '/search/openings',
    heading: 'Opening Tenure Search',
    needsOpening: true,
    search: async (page, openingId) => {
      await page.getByLabel('Opening Id', { exact: true }).fill(openingId);
      await runSearch(page);
      await expect(page.getByText(/rows returned/)).toBeVisible();
    },
    details: async (page) => {
      const details = await firstEnabled(page, 'Details');
      if (!details) return note('SIL56: no enabled Details button');
      await details.click();
      await expect(heading(page, 'Opening Inquiry')).toBeVisible();
    },
  },
  {
    name: 'RESULTS105 Activity Search',
    menuId: 'activity-search',
    path: '/search/activities',
    heading: 'Activity Search',
    needsOpening: true,
    search: async (page, openingId) => {
      await page.getByLabel('Opening ID', { exact: true }).fill(openingId);
      await runSearch(page);
    },
  },
  {
    name: 'RESULTS110 Standards Unit Search',
    menuId: 'su-search',
    path: '/search/standards-units',
    heading: 'Standards Unit Search',
    needsOpening: true,
    search: async (page, openingId) => {
      await page.getByLabel('Opening ID', { exact: true }).fill(openingId);
      await runSearch(page);
    },
  },
  {
    name: 'SIL21 Client Search',
    menuId: 'client-search',
    path: '/search/clients',
    heading: 'Client Search',
    search: async (page) => {
      await page.getByLabel('Client Number', { exact: true }).fill(E2E.clientNumber);
      // Legacy SIL21 answers zero rows with an error, so the client must exist (E2E_CLIENT_NUMBER).
      await runSearch(page);
    },
  },
  {
    name: 'SIL52 BGC Zone/Sub Zone Search',
    menuId: 'bgc-search',
    path: '/search/bgc',
    heading: 'BGC Zone/Sub Zone Search',
    search: async (page) => {
      await page.getByLabel('BGC Zone', { exact: true }).fill(E2E.bgcZone);
      await runSearch(page);
    },
  },
  {
    name: 'SIL67 Activity Code Search',
    menuId: 'activity-code-search',
    path: '/search/activity-codes',
    heading: 'Activity Code Search',
    search: async (page) => {
      // "Base is mandatory."
      await ensureSelected(page.getByLabel('Base', { exact: true }));
      await runSearch(page);
    },
  },
  {
    name: 'SIL35 Silvicultural System Search',
    menuId: 'silv-system-search',
    path: '/search/silviculture-systems',
    heading: 'Silviculture System Search',
    // No criteria: the list loads on entry.
    search: async (page) => expectSearchOutcome(page),
  },
  {
    name: 'RESULTS120 Objective Search',
    menuId: 'objective-search',
    path: '/search/objectives',
    heading: 'Objective Search',
    // No validation: blank returns every objective.
    search: runSearch,
  },
  {
    name: 'RESULTS125 Damage Agent Search',
    menuId: 'damage-agent-search',
    path: '/search/damage-agents',
    heading: 'Damage Agent Search',
    search: runSearch,
  },
  {
    name: 'RESULTS501 Standards Search',
    menuId: 'standards-search',
    path: '/search/standards',
    heading: 'Standards Search',
    search: async (page) => {
      if (E2E.standardsId) {
        await page.getByLabel('Standards ID', { exact: true }).fill(E2E.standardsId);
      } else {
        await page.getByLabel('Default Standards Indicator').selectOption('Y');
      }
      await runSearch(page);
    },
    details: async (page) => {
      const details = await firstEnabled(page, 'Details');
      if (!details) return note('RESULTS501: no enabled Details button');
      await details.click();
      await expect(heading(page, /RESULTS(505|205) - Standards Proposal/)).toBeVisible();
    },
  },
  {
    name: 'RESULTS520 Projects Search',
    menuId: 'project-search',
    path: '/projects/search',
    heading: 'Projects Search',
    search: async (page) => {
      if (E2E.projectId) {
        await page.getByLabel('Project Id', { exact: true }).fill(E2E.projectId);
      } else {
        // "Project ID, Client Number or Org Unit and one other search criteria is mandatory."
        await ensureSelected(page.getByLabel('Org Unit', { exact: true }));
        await ensureSelected(page.getByLabel('Project Status', { exact: true }));
      }
      await runSearch(page);
    },
    details: async (page) => {
      const details = await firstEnabled(page, 'Details');
      if (!details) return note('RESULTS520: no enabled Details button');
      await details.click();
      await expect(heading(page, 'Maintain Project')).toBeVisible();
    },
  },
];

for (const c of CASES) {
  test(`${c.name} searches without errors`, async ({ page }) => {
    const openingId = c.needsOpening ? await resolveOpeningId(page) : '';
    await enterOrSkip(page, c.path, c.menuId);
    await expect(heading(page, c.heading)).toBeVisible();
    await c.search(page, openingId);
    if (c.details) {
      if (await hasRows(page)) await c.details(page);
      else note(`${c.name}: no rows, details not opened`);
    }
    await expectNoErrors(page);
  });
}
