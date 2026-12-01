import { InlineNotification, SkeletonText } from '@carbon/react';
import type { FC } from 'react';
import { Navigate, Route, Routes, useLocation, useParams, useSearchParams } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import OpeningProvider from '@/context/opening/OpeningProvider';
import { useOpening } from '@/context/opening/useOpening';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import {
  DEFAULT_OPENING_TAB,
  firstAllowedTab,
  matchOpeningPath,
  openingPath,
  openingTab,
  type OpeningTab,
} from '@/routes/openingTabs';
import type { Tombstone } from '@/services/openingTombstone';
import PageLayout from '@/pages/PageLayout';

import NotAuthorized from './NotAuthorized';
import OpeningTabBar from './OpeningTabBar';
import TombstoneHeader from './TombstoneHeader';
import { OPENING_TAB_SCREENS } from './tabScreens';

/** Placeholder for a tab whose screen is not ported yet. */
const PendingTab: FC<{ tab: OpeningTab }> = ({ tab }) => (
  <InlineNotification
    kind="info"
    lowContrast
    hideCloseButton
    title="Not yet available"
    subtitle={`This screen (legacy ${tab.legacyScreen}) is being ported to the new RESULTS application.`}
  />
);

/** The tab body: its ported screen, the placeholder, or a refusal when its entry action is not granted. */
const TabBody: FC<{ tab: OpeningTab }> = ({ tab }) => {
  const { can } = useMe();
  const { tombstone, loading } = useOpening();
  if (!can(tab.action)) {
    return <NotAuthorized subtitle={`You are not authorized to view ${tab.label}.`} />;
  }
  // The tab's data belongs to the loaded opening; a failed load shows only the header's message.
  if (!tombstone) return loading ? <SkeletonText paragraph lineCount={4} /> : null;
  const Screen = OPENING_TAB_SCREENS[tab.slug];
  return Screen ? <Screen /> : <PendingTab tab={tab} />;
};

const OpeningBody: FC<{ openingId: string | undefined; tab: OpeningTab | undefined }> = ({
  openingId,
  tab,
}) => {
  const { tombstone } = useOpening();
  const { can } = useMe();
  const [params] = useSearchParams();
  // Where a Go from the bare /openings page lands: ?tab= (after Clear on a tab), else Opening Inquiry,
  // else the first tab the user may enter (project roles: Projects).
  const wanted = openingTab(params.get('tab') ?? undefined)?.slug ?? DEFAULT_OPENING_TAB;
  const preferred = firstAllowedTab(can, wanted)?.slug ?? DEFAULT_OPENING_TAB;
  const title = tombstone ? `Opening ${tombstone.keys.openingId}` : 'Openings';
  return (
    <PageLayout title={title}>
      <div className="results-opening">
        <TombstoneHeader preferredTab={preferred} />
        {openingId && tab && (
          <>
            <OpeningTabBar openingId={openingId} active={tab} />
            <div className="results-opening__tab-body">
              <Routes>
                <Route path={`${tab.slug}/*`} element={<TabBody tab={tab} />} />
              </Routes>
            </div>
          </>
        )}
      </div>
    </PageLayout>
  );
};

/**
 * The opening shell, mounted at `/openings` (criteria only, legacy menu pick)
 * and `/openings/:openingId/*` (tombstone + tab bar + the tab's screen).
 * `/openings/:openingId` alone, or an unknown tab, goes to the first tab the
 * user may enter (Opening Inquiry for the main roles).
 */
const OpeningLayout: FC = () => {
  const { openingId } = useParams();
  const location = useLocation();
  const { can } = useMe();
  const match = matchOpeningPath(location.pathname);
  const tab = match?.tab;

  if (openingId && !tab) {
    const first = firstAllowedTab(can);
    return <Navigate to={first ? openingPath(openingId, first.slug) : '/'} replace />;
  }

  const initial = (location.state as { tombstone?: Tombstone } | null)?.tombstone ?? null;
  return (
    <UnsavedChangesProvider>
      <OpeningProvider openingId={openingId} tab={tab} initial={initial}>
        <OpeningBody openingId={openingId} tab={tab} />
      </OpeningProvider>
    </UnsavedChangesProvider>
  );
};

export default OpeningLayout;
