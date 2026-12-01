import { resolveOpeningId } from '../helpers/opening';
import {
  enterOrSkip,
  expect,
  expectNoErrors,
  note,
  settle,
  test,
  type Page,
} from '../helpers/smoke';

/**
 * RESULTS335/336/337/342 live maps (pages/maps). Only that the map screen,
 * its header fields and the map container (or the "no spatial data" notice)
 * render; basemap tiles are never waited for.
 */

const NO_GEOMETRY = 'No spatial data exists for this map.';

async function expectMap(page: Page): Promise<void> {
  await expect(page.locator('.results-map__title')).toHaveText(/\S/);
  await expect(page.locator('.results-map__header')).toBeVisible();
  await expect(
    page
      .locator('.results-map__canvas')
      .or(page.getByText(NO_GEOMETRY, { exact: true }))
      .first(),
  ).toBeVisible();
  await expectNoErrors(page);
}

let openingId: string;

test.beforeEach(async ({ page }) => {
  openingId = await resolveOpeningId(page);
});

for (const [name, sub] of [
  ['RESULTS335 Site Plan map', 'site-plan'],
  ['RESULTS336 Forest Cover map', 'forest-cover'],
  ['RESULTS342 Site Plan / Forest Cover overlay map', 'overlay'],
] as const) {
  test(`${name} renders`, async ({ page }) => {
    await enterOrSkip(page, `/maps/${sub}/${openingId}`);
    await expectMap(page);
  });
}

test('RESULTS337 Activity map renders (from an activity row Map link)', async ({ page }) => {
  await enterOrSkip(page, `/openings/${openingId}/activities`);
  await settle(page);
  const mapLink = page.locator('.activities__table tbody a[href*="/maps/activity/"]');
  if ((await mapLink.count()) === 0) {
    note('RESULTS315: no activity with a map (Map = Y)');
    test.skip(true, 'no activity with a map on this opening');
  }
  await mapLink.first().click();
  await page.waitForURL(/\/maps\/activity\//);
  await expectMap(page);
});
