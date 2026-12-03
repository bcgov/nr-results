import type { Locator, Page } from '@playwright/test';

/**
 * Every in-app page in the side nav, in menu order: its path, its side-nav link
 * (`side-nav-link-<navId>`, the entry's `id` in src/routes/routePaths.ts), the
 * section it sits in, and its page heading (the PageLayout `<h1>`, which is not
 * always the menu label).
 *
 * Mirrors NAV in src/routes/routePaths.ts on purpose rather than importing it: a
 * renamed path, label or heading then fails here, in one place. Keep the two in
 * step. Detail screens (an opening's tabs, inbox items, maps) need a record, so
 * they are not here.
 */
export interface PageDef {
  path: string;
  navId: string;
  section: string;
  heading: string;
}

export const PAGES: readonly PageDef[] = [
  {
    path: '/search/openings',
    navId: 'opening-search',
    section: 'Search',
    heading: 'Opening Tenure Search',
  },
  {
    path: '/search/activities',
    navId: 'activity-search',
    section: 'Search',
    heading: 'Activity Search',
  },
  {
    path: '/search/standards-units',
    navId: 'su-search',
    section: 'Search',
    heading: 'Standards Unit Search',
  },
  { path: '/search/clients', navId: 'client-search', section: 'Search', heading: 'Client Search' },
  {
    path: '/search/bgc',
    navId: 'bgc-search',
    section: 'Search',
    heading: 'BGC Zone/Sub Zone Search',
  },
  {
    path: '/search/activity-codes',
    navId: 'activity-code-search',
    section: 'Search',
    heading: 'Activity Code Search',
  },
  {
    path: '/search/silviculture-systems',
    navId: 'silv-system-search',
    section: 'Search',
    heading: 'Silviculture System Search',
  },
  {
    path: '/search/objectives',
    navId: 'objective-search',
    section: 'Search',
    heading: 'Objective Search',
  },
  {
    path: '/search/standards',
    navId: 'standards-search',
    section: 'Search',
    heading: 'Standards Search',
  },
  {
    path: '/search/damage-agents',
    navId: 'damage-agent-search',
    section: 'Search',
    heading: 'Damage Agent Search',
  },
  { path: '/inbox', navId: 'inbox', section: 'Openings', heading: 'Inbox Search' },
  { path: '/openings', navId: 'opening-inquiry', section: 'Openings', heading: 'Openings' },
  {
    path: '/projects/search',
    navId: 'project-search',
    section: 'Projects',
    heading: 'Projects Search',
  },
  {
    path: '/projects/maintain',
    navId: 'project-maintain',
    section: 'Projects',
    heading: 'Maintain Project',
  },
  {
    path: '/submission/annual-silviculture',
    navId: 'annual-silv',
    section: 'Data Submission',
    heading: 'Annual Silviculture Accomplishments',
  },
  {
    path: '/submission/amalgamation',
    navId: 'amalgamation',
    section: 'Data Submission',
    heading: 'Opening Amalgamation',
  },
  {
    path: '/submission/frpa-108',
    navId: 'frpa-108',
    section: 'Data Submission',
    heading: 'FRPA 108 Application',
  },
  {
    path: '/admin/standards',
    navId: 'standards-admin',
    section: 'Administration',
    heading: 'Standards Admin',
  },
  {
    path: '/admin/activity-codes',
    navId: 'activity-codes',
    section: 'Administration',
    heading: 'Activity Maintenance',
  },
  {
    path: '/admin/treatment-regimes',
    navId: 'treatment-regimes',
    section: 'Administration',
    heading: 'Treatment Regime List',
  },
  {
    path: '/admin/district-options',
    navId: 'district-options',
    section: 'Administration',
    heading: 'District Options',
  },
  {
    path: '/event-tracking/openings',
    navId: 'et-openings',
    section: 'Event Tracking',
    heading: 'Opening Tenure Search',
  },
  {
    path: '/event-tracking/standards',
    navId: 'et-standards',
    section: 'Event Tracking',
    heading: 'Standards Search',
  },
  { path: '/reports', navId: 'reports', section: 'Reports', heading: 'Reports' },
];

/** The opening tab bar's slugs, in order (src/routes/openingTabs.ts OPENING_TABS). */
export const OPENING_TAB_SLUGS = [
  'inquiry',
  'multi-tenure',
  'stocking-standards',
  'activities',
  'projects',
  'forest-cover',
  'milestones',
  'land-status',
  'attachments',
] as const;

/** The side nav. */
export const sideNav = (page: Page): Locator =>
  page.getByRole('navigation', { name: 'Main navigation' });

/** The side-nav link for a page (present only when the user may enter it). */
export const navLink = (page: Page, navId: string): Locator =>
  page.getByTestId(`side-nav-link-${navId}`);

/** A page's `<h1>`. */
export const pageHeading = (page: Page, name: string): Locator =>
  page.getByRole('heading', { level: 1, name, exact: true });

/** The route guard's refusal (ForbiddenPage, inside the shell). */
export const forbidden = (page: Page): Locator => page.getByTestId('forbidden-title');
