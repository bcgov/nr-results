import { gotoProtected } from '../utils';
import { expect, expectSearchOutcome, firstEnabled, heading, test, type Page } from './smoke';

/** YYYY-MM-DD, `days` days from today (negative = past). */
const isoDate = (days: number): string => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return d.toISOString().slice(0, 10);
};

/** Discovered once per worker (the suite runs with workers: 1). */
let discovered: string | undefined;
/**
 * Why discovery could not give an opening (no data, or the search failed). Kept so the
 * ~15 dependent specs skip or fail at once instead of each re-running the same search.
 */
let skipReason: string | undefined;
let failure: string | undefined;

/**
 * The opening the read-only specs look at: the first row of an SIL56 Opening
 * Tenure Search on Disturbance date in the last two years (the user's default
 * org unit applies), opened through its Details button. No environment names
 * one: the calling test skips when the search finds none.
 */
export async function resolveOpeningId(page: Page): Promise<string> {
  if (!discovered && !skipReason && !failure) {
    try {
      const found = await discoverOpeningId(page);
      if (typeof found === 'string') discovered = found;
      else skipReason = found.skip;
    } catch (e) {
      failure = e instanceof Error ? e.message.split('\n')[0] : String(e);
      throw e;
    }
  }
  if (failure) throw new Error(`opening discovery failed earlier: ${failure}`);
  test.skip(!!skipReason, skipReason);
  return discovered!;
}

async function discoverOpeningId(page: Page): Promise<string | { skip: string }> {
  await gotoProtected(page, '/search/openings');
  if (await page.getByTestId('forbidden-title').isVisible()) {
    return { skip: 'the role may not use SIL56 to find an opening' };
  }

  await page.getByRole('combobox', { name: 'Date type' }).click();
  await page.getByRole('option', { name: 'Disturbance' }).click();
  await page.getByLabel('From', { exact: true }).fill(isoDate(-730));
  await page.getByLabel('To', { exact: true }).fill(isoDate(0));
  await page.keyboard.press('Escape');
  await page.getByRole('main').getByRole('button', { name: 'Search', exact: true }).click();
  await expectSearchOutcome(page);

  const details = await firstEnabled(page, 'Details');
  if (!details) return { skip: 'the SIL56 search found no recent opening with Details' };
  await details.click();
  await page.waitForURL(/\/openings\/\d+\//);
  const id = /\/openings\/(\d+)\//.exec(new URL(page.url()).pathname)?.[1];
  expect(id, 'opening id in the URL after Details').toBeTruthy();
  return id!;
}

/** Waits for the opening shell to have loaded `openingId` (PageLayout title "Opening <id>"). */
export async function expectOpeningLoaded(page: Page, openingId: string): Promise<void> {
  await expect(heading(page, `Opening ${openingId}`)).toBeVisible();
}
