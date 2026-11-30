import { ALL_LEAVES } from './routePaths';

/**
 * Route guard. A page is allowed when the user may perform the legacy WebADE
 * screen-entry action for it (or holds its minimum role, for new screens),
 * exactly as legacy SilRequestProcessor.authorizeUserAction refused
 * unauthorised screens on entry. The server enforces the same actions on every
 * API call; this only keeps the UI from offering what would be refused.
 *
 * Pages that are not menu entries (opening tabs, detail screens) declare their
 * action in PAGE_ACTIONS.
 */
const PAGE_ACTIONS: ReadonlyArray<{ prefix: string; action: string }> = [
  { prefix: '/openings', action: 'RESULTS301OPENINGINQUIRYACTION' },
];

export function isPathAllowed(
  pathname: string,
  can: (action: string) => boolean,
  hasRole: (role: string) => boolean,
): boolean {
  const leaf = ALL_LEAVES.find((l) => pathname === l.path || pathname.startsWith(`${l.path}/`));
  if (leaf) {
    return (!leaf.action || can(leaf.action)) && (!leaf.minRole || hasRole(leaf.minRole));
  }
  const page = PAGE_ACTIONS.find(
    (p) => pathname === p.prefix || pathname.startsWith(`${p.prefix}/`),
  );
  return page ? can(page.action) : true;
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
