import { E2E } from '../helpers/env';
import { expectOpeningLoaded } from '../helpers/opening';
import { enterOrSkip, expect, expectNoErrors, heading, test } from '../helpers/smoke';
import { uniqueSuffix } from '../utils';

/**
 * Opt-in write flows (project `writes`, E2E_ALLOW_WRITES=true) on the
 * designated test opening E2E_WRITE_OPENING_ID only; never on a discovered
 * opening. Each test removes what it adds:
 *
 * - RESULTS131/132: adds an opening comment ("E2E <suffix>"), then deletes it.
 *   SILVICULTURE_COMMENT and its link table are not audited, so nothing remains (the id sequence advances).
 * - RESULTS401: uploads a ~40-byte text attachment ("e2e-<suffix>.txt"), then
 *   deletes it. OPENING_ATTACHMENT is not audited; the object-storage copy is
 *   removed after the delete commits.
 *
 * If a test fails between add and delete, the leftover is named with the
 * `e2e-` suffix (see README "Keeping the data clean").
 */

test.skip(!E2E.allowWrites, 'write flows are opt-in: set E2E_ALLOW_WRITES=true');
test.skip(!E2E.writeOpeningId, 'set E2E_WRITE_OPENING_ID to a designated test opening');

const openingId = E2E.writeOpeningId ?? '';

test('RESULTS132 add then delete an opening comment', async ({ page }) => {
  const text = `E2E ${uniqueSuffix()}`;
  await enterOrSkip(page, `/openings/${openingId}/inquiry/comments/list`);
  await expectOpeningLoaded(page, openingId);
  await expect(heading(page, 'Comment List')).toBeVisible();

  const type = page.getByLabel('Type', { exact: true });
  if (E2E.commentType) {
    await type.selectOption(E2E.commentType);
  } else {
    // STOCKING comments cannot be added from here (legacy verifySelection).
    await expect(type.locator('option:not([value=""])').first()).toBeAttached();
    const values = await type
      .locator('option')
      .evaluateAll((os) => os.map((o) => (o as HTMLOptionElement).value));
    const pick = values.find((v) => v && v !== 'STOCKING');
    expect(pick, 'a comment type other than STOCKING').toBeTruthy();
    await type.selectOption(pick!);
  }
  const add = page.getByRole('button', { name: 'Add New', exact: true });
  await expect(add, 'Add New is enabled (role may update the opening)').toBeEnabled();
  await add.click();

  await expect(heading(page, 'Comment Editor')).toBeVisible();
  await page.getByLabel('Comment', { exact: true }).fill(text);
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByText('Save successful.', { exact: true })).toBeVisible();
  await expectNoErrors(page);

  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await page
    .getByRole('dialog', { name: 'Delete comment' })
    .getByRole('button', { name: 'Delete', exact: true })
    .click();
  await expect(page.getByText('Delete successful.', { exact: true })).toBeVisible();
  await expect(heading(page, 'Comment List')).toBeVisible();
  await expect(page.getByText(text, { exact: true })).toHaveCount(0);
  await expectNoErrors(page);
});

test('RESULTS401 upload then delete an attachment', async ({ page }) => {
  const suffix = uniqueSuffix();
  const fileName = `${suffix}.txt`;
  const description = `E2E ${suffix}`;
  await enterOrSkip(page, `/openings/${openingId}/attachments`);
  await expectOpeningLoaded(page, openingId);
  await expect(heading(page, 'Attachments')).toBeVisible();

  await page.getByLabel('Description', { exact: true }).fill(description);
  await page.locator('input[type="file"]').setInputFiles({
    name: fileName,
    mimeType: 'text/plain',
    buffer: Buffer.from(`RESULTS e2e attachment ${suffix}\n`),
  });
  const save = page.getByRole('button', { name: 'Save', exact: true });
  await expect(save, 'Save is enabled (role may update the opening)').toBeEnabled();
  await save.click();
  await expect(page.getByText('Save successful.', { exact: true })).toBeVisible();
  await expectNoErrors(page);

  const row = page.locator('tbody tr').filter({ hasText: description });
  await expect(row).toHaveCount(1);
  await row.getByRole('button', { name: 'Delete', exact: true }).click();
  await page
    .getByRole('dialog', { name: 'Delete attachment' })
    .getByRole('button', { name: 'Delete', exact: true })
    .click();
  await expect(row).toHaveCount(0);
  await expectNoErrors(page);
});
