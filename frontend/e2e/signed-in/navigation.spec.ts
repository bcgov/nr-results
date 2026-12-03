import { navLink, PAGES, pageHeading } from '../helpers/nav';
import { expect, expectNoErrors, test } from '../helpers/smoke';
import { gotoProtected } from '../utils';

/**
 * Every menu entry the signed-in role is offered opens its page, by clicking it, and
 * every page it is not offered is refused by the route guard. Whatever role the test
 * account holds, nothing here depends on the environment's data. Each role's exact
 * menu is checked against forged users in e2e/mocked/role-access.spec.ts; this proves
 * the real /me answer drives the same menu.
 */

test('the signed-in user has a RESULTS role and a menu', async ({ page }) => {
  await gotoProtected(page, '/');
  await expect(page.getByTestId('unauthorized-title')).toHaveCount(0);
  await expect(page.locator('[data-testid^="side-nav-link-"]').first()).toBeAttached();
  // `/` lands on the role's first useful screen, never on the forbidden page.
  await expect(page.getByTestId('forbidden-title')).toHaveCount(0);
});

test('every offered menu entry opens its page; the rest are refused', async ({ page }) => {
  test.setTimeout(180_000);
  await gotoProtected(page, '/');
  const offered = new Set<string>();
  for (const p of PAGES) if ((await navLink(page, p.navId).count()) > 0) offered.add(p.navId);

  for (const p of PAGES) {
    await test.step(`${p.section} > ${p.navId}`, async () => {
      if (offered.has(p.navId)) {
        await gotoProtected(page, '/');
        const link = navLink(page, p.navId);
        // A section's entries are hidden until it is open.
        if (!(await link.isVisible())) {
          await page
            .getByRole('navigation', { name: 'Main navigation' })
            .getByRole('button', { name: p.section, exact: true })
            .click();
        }
        await link.click();
        await expect(page).toHaveURL(new RegExp(`${p.path}$`));
        await expect(pageHeading(page, p.heading)).toBeVisible();
        await expectNoErrors(page);
      } else if (p.path !== '/openings') {
        // The opening shell opens for any tab's action, so it is not refused with the menu entry.
        await gotoProtected(page, p.path);
        await expect(page.getByTestId('forbidden-title')).toBeVisible();
      }
    });
  }
});

test('an unknown address lands on the role’s first screen', async ({ page }) => {
  await gotoProtected(page, '/no-such-screen');
  await expect(page).not.toHaveURL(/no-such-screen/);
  await expect(page.getByTestId('forbidden-title')).toHaveCount(0);
});
