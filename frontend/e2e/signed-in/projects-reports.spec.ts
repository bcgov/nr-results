import { E2E } from '../helpers/env';
import { enterOrSkip, expect, expectNoErrors, heading, test } from '../helpers/smoke';

/**
 * RESULTS525 Maintain Project (blank, or E2E_PROJECT_ID) and the Reports page.
 * RESULTS520 Projects Search is in searches.spec.ts.
 */

test('RESULTS525 Maintain Project renders', async ({ page }) => {
  const path = E2E.projectId ? `/projects/maintain/${E2E.projectId}` : '/projects/maintain';
  await enterOrSkip(page, path, 'project-maintain');
  await expect(heading(page, 'Maintain Project')).toBeVisible();
  await expectNoErrors(page);
});

test('Reports page renders', async ({ page }) => {
  await enterOrSkip(page, '/reports', 'reports');
  await expect(heading(page, 'Reports')).toBeVisible();
  await expect(heading(page, 'JCRS Reports')).toBeVisible();
  await expect(heading(page, 'Printables in RESULTS')).toBeVisible();
  await expectNoErrors(page);
});
