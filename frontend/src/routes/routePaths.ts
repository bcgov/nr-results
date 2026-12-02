import {
  Folders,
  RecentlyViewed,
  Report,
  Search,
  Settings,
  Tree,
  Upload,
} from '@carbon/icons-react';
import type { ComponentType } from 'react';

import { env } from '../env';

/**
 * The side nav, mirroring the legacy RESULTS menu (menuLinks.js; see
 * docs/legacy/screens.md §1.1) in the same shape as nr-fta's: a small set of
 * section headings, each with an icon, holding a flat list of destinations as
 * plain labels. Carbon's SideNav nests one level, so legacy's
 * "Search > Code Table Search" and "Search > Links" sub-menus are flattened.
 *
 * Departures from legacy, as nr-fta does:
 *   - Entries under Search drop legacy's "Search" suffix, as the heading
 *     already says it ("Opening Tenure Search" is "Opening Tenures").
 *   - Legacy's top-level links (Inbox, Openings, Reports) sit inside a section,
 *     so every heading behaves the same and the collapsed rail is one icon per
 *     section.
 *   - Gating: legacy showed every item and refused unauthorised screens on
 *     entry. Here an entry is shown only when the user may enter it, using the
 *     legacy WebADE screen-entry action (`action`) the server checks; a
 *     section with no visible entry is dropped.
 *
 * Detail and tab screens (an opening's tabs, inbox items, standards regimes,
 * maps) are reached from a search or list, not from the nav, so they are not
 * here. As in nr-fta, an entry is highlighted only on its own page, and the
 * section holding that page opens on load.
 */
type MenuLeafBase = {
  id: string;
  label: string;
  /** Legacy WebADE action required to enter the screen. */
  action?: string;
  /** Required role (hasAuthority) for screens with no legacy action, e.g. new screens. */
  minRole?: string;
  /** IDIR (ministry) users only, e.g. Reports (docs/reports.md "Security"). */
  idirOnly?: boolean;
};

/** An in-app screen. */
export type RouteLeaf = MenuLeafBase & { path: string; href?: never };

/** A link to another application, opened in a new window (legacy menu links such as ESF). */
type ExternalLeaf = MenuLeafBase & { href: string; path?: never };

export type MenuLeaf = RouteLeaf | ExternalLeaf;

/** Whether a leaf is open to the user: its legacy action, its role and, if set, IDIR only. */
export function leafAllowed(
  leaf: MenuLeaf,
  can: (action: string) => boolean,
  hasRole: (role: string) => boolean,
  isIdir: boolean,
): boolean {
  return (
    (!leaf.action || can(leaf.action)) &&
    (!leaf.minRole || hasRole(leaf.minRole)) &&
    (!leaf.idirOnly || isIdir)
  );
}

/** A heading with its destinations. */
export type MenuSection = {
  id: string;
  label: string;
  /** Beside the heading, and alone in the collapsed rail (clicking it opens the nav on this section). */
  icon: ComponentType;
  items: MenuLeaf[];
};

const NAV: MenuSection[] = [
  {
    id: 'search',
    label: 'Search',
    icon: Search,
    items: [
      {
        id: 'opening-search',
        label: 'Opening Tenures',
        path: '/search/openings',
        action: 'RESULTS56OPENTENSRCHACTION',
      },
      {
        id: 'activity-search',
        label: 'Activities',
        path: '/search/activities',
        action: 'RESULTS105ACTIVITYSEARCHACTION',
      },
      {
        id: 'su-search',
        label: 'Standards Units',
        path: '/search/standards-units',
        action: 'RESULTS110STDUNITSRCHACTION',
      },
      {
        id: 'client-search',
        label: 'Clients',
        path: '/search/clients',
        action: 'SIL21CLIENTSEARCH',
      },
      {
        id: 'bgc-search',
        label: 'BGC Zones/Subzones',
        path: '/search/bgc',
        action: 'SIL52BGCSEARCHACTION',
      },
      {
        id: 'activity-code-search',
        label: 'Activity Codes',
        path: '/search/activity-codes',
        action: 'SIL67ACTIVITYCODESEARCHACTION',
      },
      {
        id: 'silv-system-search',
        label: 'Silvicultural Systems',
        path: '/search/silviculture-systems',
        action: 'SIL35SILVSYSSRCHACTION',
      },
      {
        id: 'objective-search',
        label: 'Objectives',
        path: '/search/objectives',
        action: 'RESULTS120OBJECTIVESEARCHACTION',
      },
      {
        id: 'standards-search',
        label: 'Standards',
        path: '/search/standards',
        action: 'RESULTS501STDSSRCHACTION',
      },
      {
        id: 'damage-agent-search',
        label: 'Damage Agents',
        path: '/search/damage-agents',
        action: 'RESULTS125DAMAGEAGENTSRCHACTION',
      },
    ],
  },
  // Legacy top-level links Inbox and Openings.
  {
    id: 'openings',
    label: 'Openings',
    icon: Tree,
    items: [
      { id: 'inbox', label: 'Inbox', path: '/inbox', action: 'RESULTS201INBOXSRCHACTION' },
      {
        id: 'opening-inquiry',
        label: 'Opening Inquiry',
        path: '/openings',
        action: 'RESULTS301OPENINGINQUIRYACTION',
      },
    ],
  },
  {
    id: 'projects',
    label: 'Projects',
    icon: Folders,
    items: [
      {
        id: 'project-search',
        label: 'Project Search',
        path: '/projects/search',
        action: 'RESULTS520PROJECTSSEARCHACTION',
      },
      {
        id: 'project-maintain',
        label: 'Maintain Project',
        path: '/projects/maintain',
        action: 'RESULTS525MAINTAINPROJECTACTION',
      },
    ],
  },
  {
    id: 'data-submission',
    label: 'Data Submission',
    icon: Upload,
    items: [
      // Legacy xml-url (= esf-url): XML submissions stay in ESF, which opens in
      // a new window and checks its own access. Legacy showed the link to
      // everyone; it is hidden when VITE_ESF_URL is not set.
      {
        id: 'xml-submission',
        label: 'XML Submission',
        href: env.VITE_ESF_URL ?? '',
      },
      {
        id: 'annual-silv',
        label: 'Annual Silviculture Accomplishments',
        path: '/submission/annual-silviculture',
        action: 'RESULTS341ANNUALSILVACCOMPACTION',
      },
      {
        id: 'amalgamation',
        label: 'Opening Amalgamation',
        path: '/submission/amalgamation',
        action: 'RESULTS345OPENAMALGACTION',
      },
      {
        id: 'frpa-108',
        label: 'FRPA 108 Application',
        path: '/submission/frpa-108',
        action: 'RESULTS108FRPAAPPACTION',
      },
    ],
  },
  {
    id: 'admin',
    label: 'Administration',
    icon: Settings,
    items: [
      {
        id: 'standards-admin',
        label: 'Standards',
        path: '/admin/standards',
        action: 'RESULTS501STDSSRCHACTION',
      },
      {
        id: 'activity-codes',
        label: 'Activity Codes',
        path: '/admin/activity-codes',
        action: 'RESULTS510ACTIVITYMAINTACTION',
      },
      {
        id: 'treatment-regimes',
        label: 'Treatment Regimes',
        path: '/admin/treatment-regimes',
        action: 'RESULTS530TREATMENTREGIMEACTION',
      },
      {
        id: 'district-options',
        label: 'District Options',
        path: '/admin/district-options',
        action: 'RESULTS515DISTRICTOPTIONSACTION',
      },
    ],
  },
  {
    id: 'event-tracking',
    label: 'Event Tracking',
    icon: RecentlyViewed,
    items: [
      {
        id: 'et-openings',
        label: 'Opening Tenures',
        path: '/event-tracking/openings',
        action: 'RESULTS610EVENTTRACKHISTACTION',
      },
      {
        id: 'et-standards',
        label: 'Standards',
        path: '/event-tracking/standards',
        action: 'RESULTS610EVENTTRACKHISTACTION',
      },
    ],
  },
  // Legacy "Reports" was an ungated top-level link to the JCRS reports folder; the reports now run in
  // the API (docs/reports.md) for IDIR (ministry) users with a main RESULTS role. JCRS reports never
  // scoped rows to a licensee's clients, so licensees don't get the page (user decision).
  {
    id: 'reports',
    label: 'Reports',
    icon: Report,
    // minRole VIEW_ONLY = any main role (each implies the ones below it); project-only
    // users are refused, as the API's MINISTRY_REPORTS rule refuses them.
    items: [
      {
        id: 'reports',
        label: 'Reports',
        path: '/reports',
        minRole: 'RESULTS_VIEW_ONLY',
        idirOnly: true,
      },
    ],
  },
];

/** Every in-app leaf, flattened (for the route guard and the route table). */
export const ALL_LEAVES: RouteLeaf[] = NAV.flatMap((section) => section.items).filter(
  (leaf): leaf is RouteLeaf => leaf.path !== undefined,
);

/**
 * The nav filtered to what the user may enter. `can` is the legacy WebADE
 * canPerformAction; `hasRole` is legacy hasAuthority. Sections left empty are dropped.
 */
export function getMenuSections(
  can: (action: string) => boolean,
  hasRole: (role: string) => boolean,
  isIdir = false,
): MenuSection[] {
  const allowed = (leaf: MenuLeaf) => leaf.href !== '' && leafAllowed(leaf, can, hasRole, isIdir);
  return NAV.map((section) => ({ ...section, items: section.items.filter(allowed) })).filter(
    (section) => section.items.length > 0,
  );
}

/** The id of the section holding the page at `path` (exact match, as nr-fta), or undefined. */
export function sectionIdForPath(sections: MenuSection[], path: string): string | undefined {
  return sections.find((section) => section.items.some((item) => item.path === path))?.id;
}
