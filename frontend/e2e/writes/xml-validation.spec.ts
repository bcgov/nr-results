import { readFileSync } from 'node:fs';
import path from 'node:path';

import { E2E } from '../helpers/env';
import { enterOrSkip, expect, heading, test } from '../helpers/smoke';
import { uniqueSuffix } from '../utils';

/**
 * Opt-in XML submission flows (project `writes`, E2E_ALLOW_WRITES=true).
 *
 * - Schema rejection: a tiny non-RESULTS XML file is refused at upload with
 *   422 and nothing is stored (XmlSubmissionUploadService: "nothing stored on
 *   failure"). Writes nothing.
 * - Validation only (needs E2E_XML_FILE, a valid RESULTS XML whose client and
 *   district the account may submit for): the full pipeline runs and every
 *   opening is rolled back, so no THE table changes. It does store the
 *   submission record and original file in object storage
 *   (xml-submissions/<id>/...), takes a submission id, shows in the XML
 *   submission list as "(validation only)" and may e-mail the submitter.
 */

test.skip(!E2E.allowWrites, 'write flows are opt-in: set E2E_ALLOW_WRITES=true');

test('XML upload: a non-RESULTS file is rejected at the schema check', async ({ page }) => {
  await enterOrSkip(page, '/submission/xml', 'xml-submission');
  await expect(heading(page, 'XML Submission')).toBeVisible();
  const name = `${uniqueSuffix()}.xml`;
  await page.locator('input[type="file"]').setInputFiles({
    name,
    mimeType: 'text/xml',
    buffer: Buffer.from('<?xml version="1.0" encoding="UTF-8"?><notResults/>\n'),
  });
  // Validation only as well, belt and braces: even if accepted, nothing would be saved.
  await page.getByLabel('Validation only (check the file, save nothing)').check({ force: true });
  await page.getByRole('button', { name: 'Submit', exact: true }).click();
  await expect(page.getByText('Please correct the following', { exact: true })).toBeVisible();
  await expect(page.getByText(/^Submission \d+ received$/)).toHaveCount(0);
});

test('XML upload: validation only with E2E_XML_FILE', async ({ page }) => {
  test.skip(!E2E.xmlFile, 'set E2E_XML_FILE to a valid RESULTS XML file');
  const file = path.resolve(E2E.xmlFile!);
  await enterOrSkip(page, '/submission/xml', 'xml-submission');
  await page.locator('input[type="file"]').setInputFiles({
    name: path.basename(file),
    mimeType: 'text/xml',
    buffer: readFileSync(file),
  });
  const validationOnly = page.getByLabel('Validation only (check the file, save nothing)');
  await validationOnly.check({ force: true });
  await expect(validationOnly).toBeChecked();
  await page.getByRole('button', { name: 'Submit', exact: true }).click();

  const received = page.getByText(/^Submission \d+ received$/);
  await expect(received).toBeVisible();
  await expect(page.getByText('Validation only: nothing will be saved.')).toBeVisible();
  const id = /Submission (\d+) received/.exec(await received.innerText())?.[1];
  expect(id, 'submission id').toBeTruthy();

  await page.getByRole('link', { name: id!, exact: true }).click();
  await expect(heading(page, `XML Submission ${id}`)).toBeVisible();
  await expect(page.locator('.xml-submission__summary')).toContainText('Validation only');
});
