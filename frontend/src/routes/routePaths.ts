import {
  Email,
  Folders,
  RecentlyViewed,
  Report,
  Search,
  Settings,
  Tree,
  Upload,
} from '@carbon/icons-react';
import type { ComponentType } from 'react';

/**
 * The side nav, mirroring the legacy RESULTS menu (menuLinks.js; see
 * docs/legacy/screens.md §1.1). Carbon's SideNav nests one level, so the
 * legacy "Search > Code Table Search" and "Search > Links" sub-menus are
 * flattened into their parent.
 *
 * Gating: legacy showed every menu item and refused unauthorised screens on
 * entry. Here an entry is shown only when the user may enter that screen,
 * using the same legacy WebADE screen-entry action (`action`) the server
 * checks, so the menu never offers a screen that would be refused.
 * `external` entries open in a new window, as legacy did.
 */
export type MenuLeaf = {
  id: string;
  label: string;
  path: string;
  /** Legacy WebADE action required to enter the screen. */
  action?: string;
  /** Required role (hasAuthority) for screens with no legacy action, e.g. new screens. */
  minRole?: string;
  external?: boolean;
  icon?: ComponentType;
};

export type MenuParent = {
  id: string;
  label: string;
  icon?: ComponentType;
  children: MenuLeaf[];
};

export type MenuItem = MenuLeaf | MenuParent;

export function isMenuParent(item: MenuItem): item is MenuParent {
  return 'children' in item;
}

export const NAV: MenuItem[] = [
  {
    id: 'search',
    label: 'Search',
    icon: Search,
    children: [
      {
        id: 'opening-search',
        label: 'Opening Tenure Search',
        path: '/search/openings',
        action: 'RESULTS56OPENTENSRCHACTION',
      },
      {
        id: 'activity-search',
        label: 'Activity Search',
        path: '/search/activities',
        action: 'RESULTS105ACTIVITYSEARCHACTION',
      },
      {
        id: 'su-search',
        label: 'Standards Unit Search',
        path: '/search/standards-units',
        action: 'RESULTS110STDUNITSRCHACTION',
      },
      {
        id: 'client-search',
        label: 'Client Search',
        path: '/search/clients',
        action: 'SIL21CLIENTSEARCH',
      },
      {
        id: 'bgc-search',
        label: 'BGC Zone/Sub Zone Search',
        path: '/search/bgc',
        action: 'SIL52BGCSEARCHACTION',
      },
      {
        id: 'activity-code-search',
        label: 'Activity Code Search',
        path: '/search/activity-codes',
        action: 'SIL67ACTIVITYCODESEARCHACTION',
      },
      {
        id: 'silv-system-search',
        label: 'Silvicultural System Search',
        path: '/search/silviculture-systems',
        action: 'SIL35SILVSYSSRCHACTION',
      },
      {
        id: 'objective-search',
        label: 'Objective Search',
        path: '/search/objectives',
        action: 'RESULTS120OBJECTIVESEARCHACTION',
      },
      {
        id: 'standards-search',
        label: 'Standards Search',
        path: '/search/standards',
        action: 'RESULTS501STDSSRCHACTION',
      },
      {
        id: 'damage-agent-search',
        label: 'Damage Agent Search',
        path: '/search/damage-agents',
        action: 'RESULTS125DAMAGEAGENTSRCHACTION',
      },
    ],
  },
  { id: 'inbox', label: 'Inbox', path: '/inbox', action: 'RESULTS201INBOXSRCHACTION', icon: Email },
  {
    id: 'openings',
    label: 'Openings',
    path: '/openings',
    action: 'RESULTS301OPENINGINQUIRYACTION',
    icon: Tree,
  },
  {
    id: 'projects',
    label: 'Projects',
    icon: Folders,
    children: [
      {
        id: 'project-search',
        label: 'Projects Search',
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
    children: [
      // Replaces the external ESF "XML Submission" link. No legacy WebADE
      // action existed (ESF gated it), so it requires the data-entry role.
      {
        id: 'xml-submission',
        label: 'XML Submission',
        path: '/submission/xml',
        minRole: 'RESULTS_UPDATE',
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
    label: 'Admin',
    icon: Settings,
    children: [
      {
        id: 'standards-admin',
        label: 'Standards Admin',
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
    children: [
      {
        id: 'et-openings',
        label: 'Opening Tenure Search',
        path: '/event-tracking/openings',
        action: 'RESULTS610EVENTTRACKHISTACTION',
      },
      {
        id: 'et-standards',
        label: 'Standards Search',
        path: '/event-tracking/standards',
        action: 'RESULTS610EVENTTRACKHISTACTION',
      },
    ],
  },
  // Legacy "Reports" was an ungated link to the JCRS reports folder.
  { id: 'reports', label: 'Reports', path: '/reports', icon: Report },
];

/** Every leaf, flattened (for the route guard). */
export const ALL_LEAVES: MenuLeaf[] = NAV.flatMap((i) => (isMenuParent(i) ? i.children : [i]));

/**
 * The nav filtered to what the user may enter. `can` is the legacy WebADE
 * canPerformAction; `hasRole` is legacy hasAuthority.
 */
export function getMenuEntries(
  can: (action: string) => boolean,
  hasRole: (role: string) => boolean,
): MenuItem[] {
  const allowed = (leaf: MenuLeaf) =>
    (!leaf.action || can(leaf.action)) && (!leaf.minRole || hasRole(leaf.minRole));
  const out: MenuItem[] = [];
  for (const item of NAV) {
    if (isMenuParent(item)) {
      const children = item.children.filter(allowed);
      if (children.length > 0) out.push({ ...item, children });
    } else if (allowed(item)) {
      out.push(item);
    }
  }
  return out;
}
