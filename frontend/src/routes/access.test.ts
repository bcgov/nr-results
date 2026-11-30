import { defaultRoute, isPathAllowed } from './access';
import { getMenuEntries, isMenuParent } from './routePaths';

const canFrom = (actions: string[]) => (a: string) => actions.includes(a);
const noRoles = () => false;

describe('menu and route gating by legacy WebADE actions', () => {
  it('shows only screens the user may enter, dropping empty groups', () => {
    const menu = getMenuEntries(canFrom(['RESULTS56OPENTENSRCHACTION']), noRoles);
    const search = menu.find((m) => m.id === 'search');
    expect(search && isMenuParent(search) ? search.children.map((c) => c.id) : []).toEqual([
      'opening-search',
    ]);
    expect(menu.find((m) => m.id === 'projects')).toBeUndefined();
    // Reports was an ungated JCRS link in legacy.
    expect(menu.find((m) => m.id === 'reports')).toBeDefined();
  });

  it('XML submission needs the data-entry role (ESF had no WebADE action)', () => {
    expect(isPathAllowed('/submission/xml', canFrom([]), noRoles)).toBe(false);
    expect(isPathAllowed('/submission/xml', canFrom([]), (r) => r === 'RESULTS_UPDATE')).toBe(true);
  });

  it('guards opening tabs by the 301 entry action', () => {
    expect(isPathAllowed('/openings/123', canFrom([]), noRoles)).toBe(false);
    expect(
      isPathAllowed('/openings/123', canFrom(['RESULTS301OPENINGINQUIRYACTION']), noRoles),
    ).toBe(true);
  });

  it('lands project-only users on Projects Search', () => {
    expect(defaultRoute(canFrom(['RESULTS520PROJECTSSEARCHACTION']))).toBe('/projects/search');
    expect(defaultRoute(canFrom(['RESULTS56OPENTENSRCHACTION']))).toBe('/search/openings');
  });
});
