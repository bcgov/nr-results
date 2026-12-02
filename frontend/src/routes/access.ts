import { isOpeningPathAllowed, matchOpeningPath } from './openingTabs';
import { ALL_LEAVES } from './routePaths';

/**
 * Route guard. A page is allowed when the user may perform the legacy WebADE
 * screen-entry action for it (or holds its minimum role, for new screens),
 * exactly as legacy SilRequestProcessor.authorizeUserAction refused
 * unauthorised screens on entry. The server enforces the same actions on every
 * API call; this only keeps the UI from offering what would be refused.
 *
 * Pages that are not menu entries (detail screens) declare their action in
 * PAGE_ACTIONS. The opening shell (`/openings`, `/openings/:id/<tab>`) is
 * gated per tab by routes/openingTabs.ts.
 */
export const PAGE_ACTIONS: ReadonlyArray<{
  prefix: string;
  action: string;
  legacyScreen: string;
  title: string;
}> = [
  {
    prefix: '/standards',
    action: 'RESULTS505STDSPROPOSALACTION',
    legacyScreen: 'RESULTS505 / RESULTS205 Standards Proposal',
    title: 'Standards Proposal',
  },
  {
    prefix: '/maps',
    action: 'RESULTS335SPMAPACTION',
    legacyScreen: 'RESULTS335/336/337/342 Maps',
    title: 'Maps',
  },
  {
    prefix: '/event-tracking/history',
    action: 'RESULTS610EVENTTRACKHISTACTION',
    legacyScreen: 'RESULTS610 Event Tracking History',
    title: 'Event Tracking History',
  },
];

/** Sub-screens of a menu screen, each gated by its own legacy action (as well as the menu's). */
const SUB_SCREEN_ACTIONS: ReadonlyArray<{ prefix: string; action: string }> = [
  // RESULTS531 Treatment Regime Details below RESULTS530.
  { prefix: '/admin/treatment-regimes', action: 'RESULTS531TREATMENTREGIMEDETAILSACTION' },
  // RESULTS205 Standards Proposal and RESULTS210 Amalgamation, opened from the RESULTS201 inbox.
  { prefix: '/inbox/standards', action: 'RESULTS205STDSPROPOSALACTION' },
  { prefix: '/inbox/amalgamations', action: 'RESULTS210AMGAPPACTION' },
  // Maps (live web maps, phase 10): each legacy map screen keeps its own action.
  { prefix: '/maps/forest-cover', action: 'RESULTS336MAPACTION' },
  { prefix: '/maps/activity', action: 'RESULTS337ACTIVITYMAPACTION' },
  { prefix: '/maps/overlay', action: 'RESULTS342SPFCOVERLAYMAPACTION' },
  // RESULTS615 details below RESULTS610.
  { prefix: '/event-tracking/history/details', action: 'RESULTS615EVENTTRACKDETACTION' },
  // RESULTS525 maintain project, reached from 520/521.
  { prefix: '/projects/maintain', action: 'RESULTS525MAINTAINPROJECTACTION' },
];

export function isPathAllowed(
  pathname: string,
  can: (action: string) => boolean,
  hasRole: (role: string) => boolean,
): boolean {
  if (matchOpeningPath(pathname)) return isOpeningPathAllowed(pathname, can);
  // RESULTS205 reached from RESULTS501 (/standards/:regimeId/review) keeps its own entry action.
  if (/^\/standards\/[^/]+\/review(\/|$)/.test(pathname) && !can('RESULTS205STDSPROPOSALACTION')) {
    return false;
  }
  // Sub-screens below a menu path that have their own legacy entry action.
  const sub = SUB_SCREEN_ACTIONS.find((p) => pathname.startsWith(`${p.prefix}/`));
  if (sub && !can(sub.action)) return false;
  const page = PAGE_ACTIONS.find(
    (p) => pathname === p.prefix || pathname.startsWith(`${p.prefix}/`),
  );
  if (page) return can(page.action);
  const leaf = ALL_LEAVES.find((l) => pathname === l.path || pathname.startsWith(`${l.path}/`));
  if (leaf) {
    return (!leaf.action || can(leaf.action)) && (!leaf.minRole || hasRole(leaf.minRole));
  }
  return true;
}

/**
 * Landing page after sign-in. Legacy opened the Welcome screen (RESULTS000);
 * the first useful screen is Opening Tenure Search, which every main role may
 * enter. Project-only users land on Projects Search.
 */
export function defaultRoute(can: (action: string) => boolean): string {
  if (can('RESULTS56OPENTENSRCHACTION')) return '/search/openings';
  if (can('RESULTS520PROJECTSSEARCHACTION')) return '/projects/search';
  return '/reports';
}
