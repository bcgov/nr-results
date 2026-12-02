import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { createElement } from 'react';
import type { FC, ReactNode } from 'react';

import Layout from './components/Layout';
import SessionTimeout from './components/SessionTimeout';
import { hasAuthority } from './context/auth/authUtils';
import type { ROLE_TYPE } from './context/auth/types';
import { useAuth } from './context/auth/useAuth';
import { useMe } from './context/me/useMe';
import { useOrg } from './context/org/useOrg';
import { PAGE_ACTIONS, defaultRoute, isPathAllowed } from './routes/access';
import { ALL_LEAVES } from './routes/routePaths';
import NotificationRouteReset from './components/NotificationRouteReset';

import AuthCallback from './pages/AuthCallback';
import ForbiddenPage from './pages/ForbiddenPage';
import LandingPage from './pages/LandingPage';
import OrgSelectionPage from './pages/OrgSelectionPage';
import PendingScreenPage from './pages/PendingScreenPage';
import ActivityCodeSearchPage from './pages/search/ActivityCodeSearchPage';
import ActivitySearchPage from './pages/search/ActivitySearchPage';
import BgcSearchPage from './pages/search/BgcSearchPage';
import ClientSearchPage from './pages/search/ClientSearchPage';
import DamageAgentSearchPage from './pages/search/DamageAgentSearchPage';
import ObjectiveSearchPage from './pages/search/ObjectiveSearchPage';
import SilvSystemSearchPage from './pages/search/SilvSystemSearchPage';
import StandardsSearchPage from './pages/search/StandardsSearchPage';
import StandardsUnitSearchPage from './pages/search/StandardsUnitSearchPage';
import OpeningSearchPage from './pages/search/OpeningSearchPage';
import OpeningLayout from './pages/opening/OpeningLayout';
import AddOpeningPage from './pages/opening/add/AddOpeningPage';
import InboxRoutes from './pages/inbox/InboxRoutes';
import Frpa108Routes from './pages/frpa108/Frpa108Routes';
import ProjectSearchRoutes from './pages/projects/ProjectSearchRoutes';
import MaintainProjectRoutes from './pages/projects/MaintainProjectRoutes';
import ActivityCodesPage from './pages/admin/activityCodes/ActivityCodesPage';
import DistrictOptionsPage from './pages/admin/districtOptions/DistrictOptionsPage';
import ReportsPage from './pages/reports/ReportsPage';
import EventTrackingOpeningsPage from './pages/eventTracking/EventTrackingOpeningsPage';
import EventHistoryRoutes from './pages/eventTracking/EventHistoryRoutes';
import StandardsProposalRoutes from './pages/standards/StandardsProposalRoutes';
import MapRoutes from './pages/maps/MapRoutes';
import AnnualSilvRoutes from './pages/submission/annualSilviculture/AnnualSilvRoutes';
import AmalgamationRequestRoutes from './pages/submission/amalgamation/AmalgamationRequestRoutes';
import TreatmentRegimeRoutes from './pages/admin/treatmentRegimes/TreatmentRegimeRoutes';
import UnauthorizedPage from './pages/UnauthorizedPage';

const withLayout = (node: ReactNode) => <Layout>{node}</Layout>;

/** Legacy screen behind each menu path, shown on the placeholder until it is ported. */
const LEGACY_SCREEN: Record<string, string> = {
  '/search/openings': 'SIL56 Opening Tenure Search',
  '/search/activities': 'RESULTS105 Activity Search',
  '/search/standards-units': 'RESULTS110 Standards Unit Search',
  '/search/clients': 'SIL21 Client Search',
  '/search/bgc': 'SIL52 BGC Search',
  '/search/activity-codes': 'SIL67 Activity Code Search',
  '/search/silviculture-systems': 'SIL35 Silvicultural System Search',
  '/search/objectives': 'RESULTS120 Objective Search',
  '/search/standards': 'RESULTS501 Standards Search',
  '/search/damage-agents': 'RESULTS125 Damage Agent Search',
  '/inbox': 'RESULTS201 Inbox Search',
  '/projects/search': 'RESULTS520 Projects Search',
  '/projects/maintain': 'RESULTS525 Maintain Project',
  '/submission/annual-silviculture': 'RESULTS341 Annual Silviculture Accomplishments',
  '/submission/amalgamation': 'RESULTS345 Opening Amalgamation',
  '/submission/frpa-108': 'RESULTS108 FRPA 108 Application',
  '/admin/standards': 'RESULTS501/505 Standards Admin',
  '/admin/activity-codes': 'RESULTS510 Activity Codes',
  '/admin/treatment-regimes': 'RESULTS530/531 Treatment Regimes',
  '/admin/district-options': 'RESULTS515 District Options',
  '/event-tracking/openings': 'RESULTS610/615 Event Tracking',
  '/event-tracking/standards': 'RESULTS610/615 Event Tracking',
  '/reports': 'Reports',
};

/** Screens ported so far, by menu path. Every other menu path shows PendingScreenPage. */
/** Menu screens with their own nested routes (sub-screens below the menu path). */
const NESTED_LEAVES = new Set([
  '/admin/treatment-regimes',
  '/inbox',
  '/submission/frpa-108',
  '/submission/annual-silviculture',
  '/submission/amalgamation',
  '/projects/search',
  '/projects/maintain',
]);

const SCREENS: Record<string, FC> = {
  '/search/openings': OpeningSearchPage,
  // RESULTS530 list (index) and RESULTS531 details (`:regimeId`), incl. 315 copy mode.
  '/admin/treatment-regimes': TreatmentRegimeRoutes,
  // RESULTS201 (index) with RESULTS205 `standards/:regimeId` and RESULTS210 `amalgamations/:amalgamationId`.
  '/inbox': InboxRoutes,
  // RESULTS108 FRPA s.108 relief application.
  '/submission/frpa-108': Frpa108Routes,
  // RESULTS341, RESULTS345.
  '/submission/annual-silviculture': AnnualSilvRoutes,
  '/submission/amalgamation': AmalgamationRequestRoutes,
  // Opening shell (tombstone criteria; legacy menu Openings). Tabs: route '/openings/:openingId/*' below.
  '/openings': OpeningLayout,
  '/search/clients': ClientSearchPage,
  '/search/standards-units': StandardsUnitSearchPage,
  '/search/bgc': BgcSearchPage,
  '/search/activities': ActivitySearchPage,
  '/search/activity-codes': ActivityCodeSearchPage,
  '/search/silviculture-systems': SilvSystemSearchPage,
  '/search/objectives': ObjectiveSearchPage,
  '/search/damage-agents': DamageAgentSearchPage,
  // RESULTS501: one screen reached from three menus (legacy showed the same screen each time).
  '/search/standards': () => <StandardsSearchPage entry="search" />,
  '/admin/standards': () => <StandardsSearchPage entry="admin" />,
  '/event-tracking/standards': () => <StandardsSearchPage entry="eventTracking" />,
  // Phase 10.
  '/projects/search': ProjectSearchRoutes,
  '/projects/maintain': MaintainProjectRoutes,
  '/admin/activity-codes': ActivityCodesPage,
  '/admin/district-options': DistrictOptionsPage,
  '/reports': ReportsPage,
  '/event-tracking/openings': EventTrackingOpeningsPage,
};

/** Ported page-level screens (outside the menu), by PAGE_ACTIONS prefix; others show PendingScreenPage. */
const PAGE_SCREENS: Record<string, FC> = {
  '/standards': StandardsProposalRoutes,
  '/event-tracking/history': EventHistoryRoutes,
  '/maps': MapRoutes,
};

/** The ported screen for a menu path, or the placeholder naming its legacy screen. */
const screenFor = (path: string, title: string): ReactNode => {
  const Screen = SCREENS[path];
  return Screen ? (
    <Screen />
  ) : (
    <PendingScreenPage title={title} legacyScreen={LEGACY_SCREEN[path] ?? title} />
  );
};

/**
 * Route guard: renders ForbiddenPage (inside the shell, so the nav still
 * works) when the user may not enter the current screen.
 */
const Guarded: FC<{ children: ReactNode }> = ({ children }) => {
  const { user } = useAuth();
  const { can } = useMe();
  const location = useLocation();
  const hasRole = (r: string) => hasAuthority(user, r as ROLE_TYPE);
  if (!isPathAllowed(location.pathname, can, hasRole, user?.idpProvider === 'IDIR')) {
    return withLayout(<ForbiddenPage />);
  }
  return <>{children}</>;
};

/** True on the route Keycloak redirects back to after sign-in. */
const isAuthCallback = (): boolean =>
  window.location.pathname.replace(/\/$/, '').endsWith('/authCallback');

export default function App() {
  const { isLoggedIn, isLoading, user } = useAuth();
  const { needsOrgSelection } = useOrg();
  const { me, error: meError, can } = useMe();

  // The code exchange must finish before any routing decision.
  if (isAuthCallback()) return <AuthCallback />;

  // Avoid flashing the Landing page while a stored session is restored, or
  // routing before the user's permitted actions are known: until /me answers,
  // `can` is false for everything, so `/` (the sign-in return) would land on the
  // fallback page and every guard would refuse. MeProvider only starts loading
  // in an effect after the first signed-in render, so wait on the answer (or its
  // error), not on the loading flag.
  if (isLoading || (isLoggedIn && !needsOrgSelection && !me && !meError)) {
    return <div aria-busy="true" />;
  }

  // Signed in, but the token carries no RESULTS role (legacy: "there are no
  // RESULTS roles associated with user").
  const hasRole = isLoggedIn && (user?.roles?.length ?? 0) > 0;
  const landing = defaultRoute(can);

  return (
    <BrowserRouter>
      <NotificationRouteReset />
      {isLoggedIn && <SessionTimeout />}
      {isLoggedIn && !hasRole ? (
        <Routes>
          <Route path="*" element={<UnauthorizedPage />} />
        </Routes>
      ) : isLoggedIn && needsOrgSelection ? (
        // Multi-client BCeID user with no active client yet (legacy
        // multiClientSelection.jsp): every URL goes to the picker.
        <Routes>
          <Route path="/org-select" element={<OrgSelectionPage />} />
          <Route path="*" element={<Navigate to="/org-select" replace />} />
        </Routes>
      ) : isLoggedIn ? (
        <Routes>
          <Route path="/" element={<Navigate to={landing} replace />} />
          <Route path="/org-select" element={<OrgSelectionPage />} />
          {ALL_LEAVES.map((leaf) => (
            <Route
              key={leaf.id}
              path={NESTED_LEAVES.has(leaf.path) ? `${leaf.path}/*` : leaf.path}
              element={<Guarded>{withLayout(screenFor(leaf.path, leaf.label))}</Guarded>}
            />
          ))}
          {/* RESULTS302 Add New Opening: standalone page (no tombstone/tabs), as legacy. */}
          <Route
            path="/openings/new"
            element={<Guarded>{withLayout(<AddOpeningPage />)}</Guarded>}
          />
          {/* Opening shell: tombstone + tab bar; each tab gated by its legacy entry action (routes/openingTabs). */}
          <Route
            path="/openings/:openingId/*"
            element={<Guarded>{withLayout(<OpeningLayout />)}</Guarded>}
          />
          {/* Screens reached from rows and buttons rather than the menu (not yet ported). */}
          {PAGE_ACTIONS.map((p) => (
            <Route
              key={p.prefix}
              path={`${p.prefix}/*`}
              element={
                <Guarded>
                  {withLayout(
                    PAGE_SCREENS[p.prefix] ? (
                      createElement(PAGE_SCREENS[p.prefix])
                    ) : (
                      <PendingScreenPage title={p.title} legacyScreen={p.legacyScreen} />
                    ),
                  )}
                </Guarded>
              }
            />
          ))}
          <Route path="*" element={<Navigate to={landing} replace />} />
        </Routes>
      ) : (
        <Routes>
          <Route path="*" element={<LandingPage />} />
        </Routes>
      )}
    </BrowserRouter>
  );
}
