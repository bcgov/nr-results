import { resolveOpeningId } from '../helpers/opening';
import {
  enterOrSkip,
  expect,
  expectNoErrors,
  firstEnabled,
  hasRows,
  heading,
  note,
  runSearch,
  test,
} from '../helpers/smoke';

/**
 * Event Tracking menu: SIL56 (event-tracking entry) -> History -> RESULTS610
 * Event Tracking History -> an event -> RESULTS615 details (or RESULTS314 for
 * a stocking-standards event), and the RESULTS501 event-tracking entry.
 */

test('Event Tracking > Opening Tenure Search, RESULTS610 and RESULTS615', async ({ page }) => {
  const openingId = await resolveOpeningId(page);
  await enterOrSkip(page, '/event-tracking/openings', 'et-openings');
  await expect(heading(page, 'Opening Tenure Search')).toBeVisible();
  await page.getByLabel('Opening Id', { exact: true }).fill(openingId);
  await runSearch(page);

  const history = await firstEnabled(page, 'History');
  test.skip(!history, 'History is not offered to this role (RESULTS56OPENTENSRCHACTION/History)');
  await history!.click();
  await expect(heading(page, 'RESULTS610 - Event Tracking History')).toBeVisible();
  await expectNoErrors(page);

  const events = page.getByRole('table', { name: 'Events' });
  if ((await events.count()) === 0) return note('RESULTS610: no events for this opening');
  const link = events.locator('tbody a:not([aria-disabled="true"])').first();
  if ((await link.count()) === 0) return note('RESULTS610: no event offers details to this role');
  await link.click();
  await expect(
    heading(page, 'RESULTS615 - Event Tracking Details')
      .or(heading(page, 'Stocking Standard History Details'))
      .first(),
  ).toBeVisible();
  await expectNoErrors(page);
});

test('Event Tracking > Standards Search runs', async ({ page }) => {
  await enterOrSkip(page, '/event-tracking/standards', 'et-standards');
  await expect(heading(page, 'Standards Search')).toBeVisible();
  await page.getByLabel('Default Standards Indicator').selectOption('Y');
  await runSearch(page);
  if (!(await hasRows(page))) return note('RESULTS501 (event tracking): no rows');
  const history = await firstEnabled(page, 'History');
  if (!history) return note('RESULTS501 (event tracking): History not offered');
  await history.click();
  await expect(heading(page, 'RESULTS610 - Event Tracking History')).toBeVisible();
  await expectNoErrors(page);
});
