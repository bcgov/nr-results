import { defaultRoute, isPathAllowed } from './access';
import { getMenuSections, sectionIdForPath } from './routePaths';

const canFrom = (actions: string[]) => (a: string) => actions.includes(a);
const noRoles = () => false;
/** Any main role: legacy hasAuthority('RESULTS_VIEW_ONLY') holds for all of them. */
const mainRole = (r: string) => r === 'RESULTS_VIEW_ONLY';

describe('menu and route gating by legacy WebADE actions', () => {
  it('shows only screens the user may enter, dropping empty sections', () => {
    const menu = getMenuSections(canFrom(['RESULTS56OPENTENSRCHACTION']), noRoles);
    expect(menu.find((m) => m.id === 'search')?.items.map((c) => c.id)).toEqual(['opening-search']);
    expect(menu.find((m) => m.id === 'projects')).toBeUndefined();
    // Reports is for IDIR (ministry) users only: JCRS never scoped rows to a licensee's clients.
    expect(menu.find((m) => m.id === 'reports')).toBeUndefined();
    const idirMenu = getMenuSections(canFrom(['RESULTS56OPENTENSRCHACTION']), mainRole, true);
    expect(idirMenu.find((m) => m.id === 'reports')).toBeDefined();
  });

  it('allows the Reports page to IDIR users with a main role only (API MINISTRY_REPORTS)', () => {
    expect(isPathAllowed('/reports', canFrom([]), mainRole, false)).toBe(false);
    expect(isPathAllowed('/reports', canFrom([]), mainRole, true)).toBe(true);
    // Project-only roles hold no main role.
    expect(isPathAllowed('/reports', canFrom([]), noRoles, true)).toBe(false);
    expect(
      getMenuSections(canFrom([]), noRoles, true).find((m) => m.id === 'reports'),
    ).toBeUndefined();
  });

  it('opens the section holding the current page, on exact paths only (as nr-fta)', () => {
    const menu = getMenuSections(
      () => true,
      () => true,
    );
    expect(sectionIdForPath(menu, '/inbox')).toBe('openings');
    expect(sectionIdForPath(menu, '/search/clients')).toBe('search');
    // Detail pages reached from a list open no section.
    expect(sectionIdForPath(menu, '/openings/42/inquiry')).toBeUndefined();
  });

  it('XML Submission is a link to ESF, hidden when VITE_ESF_URL is not set', async () => {
    const submissionIds = (sections: { id: string; items: { id: string }[] }[]) =>
      sections.find((m) => m.id === 'data-submission')?.items.map((i) => i.id) ?? [];
    expect(submissionIds(getMenuSections(canFrom([]), noRoles))).not.toContain('xml-submission');

    vi.stubEnv('VITE_ESF_URL', 'https://esf.example/esf');
    vi.resetModules();
    try {
      const routes = await import('./routePaths');
      const menu = routes.getMenuSections(canFrom([]), noRoles);
      const link = menu.flatMap((m) => m.items).find((i) => i.id === 'xml-submission');
      // Legacy showed the link to everyone; ESF checks its own access.
      expect(link).toEqual(expect.objectContaining({ href: 'https://esf.example/esf' }));
      // Not an in-app screen: no route for it.
      expect(routes.ALL_LEAVES.some((l) => l.id === 'xml-submission')).toBe(false);
    } finally {
      vi.unstubAllEnvs();
      vi.resetModules();
    }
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

describe('treatment regime sub-screens', () => {
  const role = () => true;
  it('RESULTS531 details need their own action as well as RESULTS530', () => {
    const both = (a: string) =>
      a === 'RESULTS530TREATMENTREGIMEACTION' || a === 'RESULTS531TREATMENTREGIMEDETAILSACTION';
    const listOnly = (a: string) => a === 'RESULTS530TREATMENTREGIMEACTION';
    expect(isPathAllowed('/admin/treatment-regimes', listOnly, role)).toBe(true);
    expect(isPathAllowed('/admin/treatment-regimes/12', listOnly, role)).toBe(false);
    expect(isPathAllowed('/admin/treatment-regimes/12', both, role)).toBe(true);
  });
});

describe('RESULTS205 review below /standards', () => {
  it('needs the 205 action as well as the 505 page action', () => {
    const only505 = (a: string) => a === 'RESULTS505STDSPROPOSALACTION';
    const both = (a: string) =>
      a === 'RESULTS505STDSPROPOSALACTION' || a === 'RESULTS205STDSPROPOSALACTION';
    expect(isPathAllowed('/standards/12/review', only505, () => true)).toBe(false);
    expect(isPathAllowed('/standards/12/review', both, () => true)).toBe(true);
    expect(isPathAllowed('/standards/12', only505, () => true)).toBe(true);
  });
});
