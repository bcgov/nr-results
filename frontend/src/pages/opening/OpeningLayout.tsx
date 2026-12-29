import { Save } from '@carbon/icons-react';
import {
  Breadcrumb,
  BreadcrumbItem,
  Button,
  InlineNotification,
  SkeletonText,
} from '@carbon/react';
import { useEffect, useRef, type FC } from 'react';
import {
  Link,
  Navigate,
  Route,
  Routes,
  useLocation,
  useNavigate,
  useParams,
  useSearchParams,
} from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import OpeningProvider from '@/context/opening/OpeningProvider';
import { useOpening } from '@/context/opening/useOpening';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import PageLayout from '@/pages/PageLayout';
import {
  DEFAULT_OPENING_TAB,
  firstAllowedTab,
  matchOpeningPath,
  openingPath,
  openingTab,
  type OpeningTab,
} from '@/routes/openingTabs';
import type { Tombstone } from '@/services/openingTombstone';

import NotAuthorized from './NotAuthorized';
import OpeningHeaderActions from './OpeningHeaderActions';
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
  const { tombstone, headerSave, headerNotice, clearHeaderNotice } = useOpening();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const noticeRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (headerNotice?.focusKey) {
      noticeRef.current?.focus();
    }
    // Depend on the notice object so independent producers with the same focusKey still move focus.
  }, [headerNotice]);

  // Where a Go from the bare /openings page lands: ?tab= (after Clear on a tab), else Opening inquiry,
  // else the first tab the user may enter (project roles: Projects).
  const wanted = openingTab(params.get('tab') ?? undefined)?.slug ?? DEFAULT_OPENING_TAB;
  const preferred = firstAllowedTab(can, wanted)?.slug ?? DEFAULT_OPENING_TAB;
  const title = tombstone ? `Opening ${tombstone.keys.openingId}` : 'Openings';
  const statusCode = tombstone?.openingStatusCode.trim().toUpperCase() ?? '';
  const showSaveChanges = !!tombstone && tab?.slug === 'inquiry' && !!headerSave;

  const breadcrumb = tombstone ? (
    <Breadcrumb noTrailingSlash>
      <BreadcrumbItem>
        <Link
          to="/search/openings"
          onClick={(e) => {
            e.preventDefault();
            confirmDiscard(() => navigate('/search/openings'));
          }}
        >
          Opening search
        </Link>
      </BreadcrumbItem>
      <BreadcrumbItem isCurrentPage>{`Opening ${tombstone.keys.openingId}`}</BreadcrumbItem>
    </Breadcrumb>
  ) : undefined;

  const actions = tombstone ? (
    <div className="results-opening__header-actions">
      <OpeningHeaderActions />
      {showSaveChanges && headerSave && (
        <Button
          kind="primary"
          size="md"
          renderIcon={Save}
          disabled={headerSave.disabled || headerSave.busy}
          onClick={headerSave.onSave}
        >
          {headerSave.busy ? 'Saving…' : 'Save changes'}
        </Button>
      )}
    </div>
  ) : undefined;

  const statusBanner =
    statusCode === 'RET'
      ? {
          title: 'This opening is retired.',
          subtitle: "You can view it, but changes can't be saved.",
        }
      : statusCode === 'AMG'
        ? {
            title: 'This opening is amalgamated.',
            subtitle: "You can view it, but changes can't be saved.",
          }
        : null;

  return (
    <PageLayout title={title} breadcrumb={breadcrumb} actions={actions}>
      <div className="results-opening">
        {(statusBanner || headerNotice) && (
          <div className="results-opening__banners">
            {statusBanner && (
              <InlineNotification
                kind="info"
                lowContrast
                hideCloseButton
                title={statusBanner.title}
                subtitle={statusBanner.subtitle}
              />
            )}
            {headerNotice && (
              <div ref={noticeRef} tabIndex={-1} className="results-opening__notice-focus">
                <InlineNotification
                  kind={headerNotice.kind}
                  lowContrast
                  role={headerNotice.kind === 'error' ? 'alert' : 'status'}
                  hideCloseButton={headerNotice.closable === false}
                  title={headerNotice.title}
                  subtitle={
                    headerNotice.messages && headerNotice.messages.length === 1
                      ? headerNotice.messages[0]
                      : headerNotice.subtitle
                  }
                  onCloseButtonClick={() => clearHeaderNotice()}
                >
                  {headerNotice.messages && headerNotice.messages.length > 1 && (
                    <ul className="results-opening__notice-list">
                      {headerNotice.messages.map((msg) => (
                        <li key={msg}>{msg}</li>
                      ))}
                    </ul>
                  )}
                </InlineNotification>
              </div>
            )}
          </div>
        )}
        <TombstoneHeader preferredTab={preferred} />
        {openingId && tab && (
          <div className="results-opening__tabs-shell">
            <OpeningTabBar openingId={openingId} active={tab} />
            <div className="results-opening__tab-body">
              <Routes>
                <Route path={`${tab.slug}/*`} element={<TabBody tab={tab} />} />
              </Routes>
            </div>
          </div>
        )}
      </div>
    </PageLayout>
  );
};

/**
 * The opening shell, mounted at `/openings` (criteria only, legacy menu pick)
 * and `/openings/:openingId/*` (tombstone + tab bar + the tab's screen).
 * `/openings/:openingId` alone, or an unknown tab, goes to the first tab the
 * user may enter (Opening inquiry for the main roles).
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
