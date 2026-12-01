import { gotoProtected } from '../utils';
import { E2E } from './env';
import { expect, expectSearchOutcome, firstEnabled, heading, test, type Page } from './smoke';

/** Discovered once per worker (the suite runs with workers: 1). */
let discovered: string | undefined;

/**
 * The opening the read-only specs look at: E2E_OPENING_ID, else the first
 * row of an SIL56 Opening Tenure Search on Disturbance date >= E2E_DISCOVERY_FROM
 * (the user's default org unit applies), opened through its Details button.
 * Skips the calling test when no opening can be found.
 */
export async function resolveOpeningId(page: Page): Promise<string> {
  if (E2E.openingId) return E2E.openingId;
  if (discovered) return discovered;

  await gotoProtected(page, '/search/openings');
  const forbidden = await page.getByTestId('forbidden-title').isVisible();
  test.skip(forbidden, 'Set E2E_OPENING_ID: the role may not use SIL56 to discover an opening');

  await page.getByLabel('Date Type').selectOption('Disturbance');
  await page.getByLabel('From (YYYY-MM-DD)').fill(E2E.discoveryFrom);
  await page.keyboard.press('Escape');
  await page.getByRole('button', { name: 'Search', exact: true }).click();
  await expectSearchOutcome(page);

  const details = await firstEnabled(page, 'Details');
  test.skip(!details, 'Set E2E_OPENING_ID: the discovery search returned no opening with Details');
  await details!.click();
  await page.waitForURL(/\/openings\/\d+\//);
  const id = /\/openings\/(\d+)\//.exec(new URL(page.url()).pathname)?.[1];
  expect(id, 'opening id in the URL after Details').toBeTruthy();
  discovered = id;
  return id!;
}

/** Waits for the opening shell to have loaded `openingId` (PageLayout title "Opening <id>"). */
export async function expectOpeningLoaded(page: Page, openingId: string): Promise<void> {
  await expect(heading(page, `Opening ${openingId}`)).toBeVisible();
}
