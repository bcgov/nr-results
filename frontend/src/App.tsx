import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import type { FC, ReactNode } from 'react';

import Layout from './components/Layout';
import SessionTimeout from './components/SessionTimeout';
import { hasAuthority } from './context/auth/authUtils';
import type { ROLE_TYPE } from './context/auth/types';
import { useAuth } from './context/auth/useAuth';
import { useMe } from './context/me/useMe';
import { useOrg } from './context/org/useOrg';
import { defaultRoute, isPathAllowed } from './routes/access';
import { ALL_LEAVES } from './routes/routePaths';

import AuthCallback from './pages/AuthCallback';
import ForbiddenPage from './pages/ForbiddenPage';
import LandingPage from './pages/LandingPage';
import OrgSelectionPage from './pages/OrgSelectionPage';
import PendingScreenPage from './pages/PendingScreenPage';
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
  '/openings': 'RESULTS301–401 Opening tabs',
  '/projects/search': 'RESULTS520 Projects Search',
  '/projects/maintain': 'RESULTS525 Maintain Project',
  '/submission/xml': 'ESF XML Submission',
  '/submission/annual-silviculture': 'RESULTS341 Annual Silviculture Accomplishments',
  '/submission/amalgamation': 'RESULTS345 Opening Amalgamation',
  '/submission/frpa-108': 'RESULTS108 FRPA 108 Application',
  '/admin/standards': 'RESULTS501/505 Standards Admin',
  '/admin/activity-codes': 'RESULTS510 Activity Codes',
  '/admin/treatment-regimes': 'RESULTS530/531 Treatment Regimes',
  '/admin/district-options': 'RESULTS515 District Options',
  '/event-tracking/openings': 'RESULTS610/615 Event Tracking',
  '/event-tracking/standards': 'RESULTS610/615 Event Tracking',
  '/reports': 'JCRS Reports',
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
  if (!isPathAllowed(location.pathname, can, hasRole)) {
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
  const { me, isLoading: meLoading, can } = useMe();

  // The code exchange must finish before any routing decision.
  if (isAuthCallback()) return <AuthCallback />;

  // Avoid flashing the Landing page while a stored session is restored, or
  // the nav before the user's permitted actions are known.
  if (isLoading || (isLoggedIn && !needsOrgSelection && !me && meLoading)) {
    return <div aria-busy="true" />;
  }

  // Signed in, but the token carries no RESULTS role (legacy: "there are no
  // RESULTS roles associated with user").
  const hasRole = isLoggedIn && (user?.roles?.length ?? 0) > 0;
  const landing = defaultRoute(can);

  return (
    <BrowserRouter>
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
              path={leaf.path}
              element={
                <Guarded>
                  {withLayout(
                    <PendingScreenPage
                      title={leaf.label}
                      legacyScreen={LEGACY_SCREEN[leaf.path] ?? leaf.label}
                    />,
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
