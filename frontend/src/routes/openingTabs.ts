/**
 * The opening tab bar (legacy `resultsTags:resultsTabs tabSet="openings"`,
 * docs/legacy/screens.md C3), in legacy order. Each tab is a child route of
 * `/openings/:openingId` and is entered with its legacy WebADE screen action,
 * exactly as the legacy tab link (`<screen>Action.do?userAction=`) was checked.
 *
 * Screen agents: a tab's screen is mounted at `/openings/:openingId/<slug>/*`
 * (anything after the slug is the screen's own sub-route, e.g.
 * `/openings/42/activities/9001` for RESULTS317). Button actions are
 * `${tab.action}/<Button label>` (e.g. `RESULTS305MULTITENUREACTION/Save`).
 */
export interface OpeningTab {
  slug: string;
  label: string;
  /** Legacy WebADE screen-entry action. */
  action: string;
  /** Legacy screen(s) behind the tab, shown on the placeholder until ported. */
  legacyScreen: string;
}

export const OPENING_TABS: readonly OpeningTab[] = [
  {
    slug: 'inquiry',
    label: 'Opening Inquiry',
    action: 'RESULTS301OPENINGINQUIRYACTION',
    legacyScreen: 'RESULTS301 Opening Inquiry',
  },
  {
    slug: 'multi-tenure',
    label: 'Multi-Tenure',
    action: 'RESULTS305MULTITENUREACTION',
    legacyScreen: 'RESULTS305 Multi-Tenure',
  },
  {
    slug: 'stocking-standards',
    label: 'Stocking Standards',
    action: 'RESULTS310STOCKINGSTDSACTION',
    legacyScreen: 'RESULTS310 Stocking Standards',
  },
  {
    slug: 'activities',
    label: 'Activities',
    action: 'RESULTS315ACTIVITIESACTION',
    legacyScreen: 'RESULTS315 Activities (316/317)',
  },
  {
    slug: 'projects',
    label: 'Projects',
    action: 'RESULTS521OPENINGPROJECTSACTION',
    legacyScreen: 'RESULTS521 Opening Projects',
  },
  {
    slug: 'forest-cover',
    label: 'Forest Cover',
    action: 'RESULTS320FORESTCOVSUMMACTION',
    legacyScreen: 'RESULTS320 Forest Cover Summary (321)',
  },
  {
    slug: 'milestones',
    label: 'Milestones',
    action: 'RESULTS325MILESTONESACTION',
    legacyScreen: 'RESULTS325 Milestones',
  },
  {
    slug: 'land-status',
    label: 'Land Status',
    action: 'RESULTS330LANDSTATUSACTION',
    legacyScreen: 'RESULTS330 Land Status',
  },
  {
    slug: 'attachments',
    label: 'Attachments',
    action: 'RESULTS401ATTACHMENTSACTION',
    legacyScreen: 'RESULTS401 Attachments',
  },
];

/** The tab a menu pick or search "Details" opens (legacy: Opening Inquiry). */
export const DEFAULT_OPENING_TAB = 'inquiry';

export const openingTab = (slug: string | undefined): OpeningTab | undefined =>
  OPENING_TABS.find((t) => t.slug === slug);

/** `/openings/:id/:tab` (tab defaults to Opening Inquiry). */
export const openingPath = (openingId: string | number, slug: string = DEFAULT_OPENING_TAB) =>
  `/openings/${openingId}/${slug}`;

/** The first tab the user may enter, preferring `preferred` (legacy menu pick: Opening Inquiry). */
export function firstAllowedTab(
  can: (action: string) => boolean,
  preferred: string = DEFAULT_OPENING_TAB,
): OpeningTab | undefined {
  const want = openingTab(preferred);
  if (want && can(want.action)) return want;
  return OPENING_TABS.find((t) => can(t.action));
}

/**
 * Parses an opening shell path. `null` when the path is not under /openings.
 * `tab` is undefined for `/openings` and `/openings/:id`; `unknownTab` is set
 * when the segment after the id is not a tab.
 */
/** Entry action of RESULTS302 Add New Opening (`/openings/new`). */
export const ADD_OPENING_ACTION = 'RESULTS302ADDOPENINGACTION';

export function matchOpeningPath(
  pathname: string,
): { openingId?: string; tab?: OpeningTab; unknownTab?: boolean } | null {
  if (pathname !== '/openings' && !pathname.startsWith('/openings/')) return null;
  const [, openingId, slug] = pathname.split('/').filter(Boolean);
  const tab = openingTab(slug);
  return { openingId, tab, unknownTab: !!slug && !tab };
}

/**
 * Route guard for the shell: a tab needs its own entry action; the shell
 * itself (criteria form, `/openings/:id` redirect) needs any tab's.
 */
export function isOpeningPathAllowed(pathname: string, can: (action: string) => boolean): boolean {
  const m = matchOpeningPath(pathname);
  if (!m) return false;
  // RESULTS302 Add New Opening: its own page at /openings/new (no tombstone or tabs).
  if (m.openingId === 'new') return !m.tab && !m.unknownTab && can(ADD_OPENING_ACTION);
  if (m.tab) return can(m.tab.action);
  return OPENING_TABS.some((t) => can(t.action));
}
