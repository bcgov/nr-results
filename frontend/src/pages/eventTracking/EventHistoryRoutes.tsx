import { Breadcrumb, BreadcrumbItem, Button, InlineNotification } from '@carbon/react';
import { useMemo, type FC } from 'react';
import { Link, Navigate, Route, Routes, useSearchParams } from 'react-router-dom';

import PageLayout from '@/pages/PageLayout';
import { openingPath } from '@/routes/openingTabs';

import EventDetailScreen from './EventDetailScreen';
import EventHistoryScreen from './EventHistoryScreen';
import { ownerFromQuery, type EventOwner } from './eventTrackingApi';
import { useBack } from './useBack';

/** Shown when the query names no opening or standards regime (legacy needed the bucket's values). */
export const NO_OWNER = 'Choose an opening or a standards regime to see its event history.';

/** The owner of the query, stable while the query names the same one. */
function useOwner(): EventOwner | null {
  const [params] = useSearchParams();
  const type = params.get('type') ?? '';
  const openingId = params.get('openingId') ?? '';
  const standardsId = params.get('standardsId') ?? params.get('standardsRegimeId') ?? '';
  return useMemo(
    () => ownerFromQuery(new URLSearchParams({ type, openingId, standardsId })),
    [type, openingId, standardsId],
  );
}

const Missing: FC = () => (
  <InlineNotification kind="info" lowContrast hideCloseButton title={NO_OWNER} />
);

const HistoryBreadcrumb: FC<{ owner: EventOwner }> = ({ owner }) => (
  <Breadcrumb noTrailingSlash>
    {owner.type === 'O' ? (
      <>
        <BreadcrumbItem>
          <Link to="/search/openings">Opening search</Link>
        </BreadcrumbItem>
        <BreadcrumbItem>
          <Link to={openingPath(owner.openingId)}>{`Opening ${owner.openingId}`}</Link>
        </BreadcrumbItem>
      </>
    ) : (
      <BreadcrumbItem>
        <Link to="/search/standards">Standards search</Link>
      </BreadcrumbItem>
    )}
    <BreadcrumbItem isCurrentPage>History</BreadcrumbItem>
  </Breadcrumb>
);

/** Where Back goes when there is no in-app page to return to. */
const fallbackBack = (owner: EventOwner) =>
  owner.type === 'O' ? openingPath(owner.openingId) : '/event-tracking/standards';

const HistoryPage: FC = () => {
  const owner = useOwner();
  const back = useBack(owner ? fallbackBack(owner) : '/event-tracking/openings');
  return (
    <PageLayout
      title="History"
      breadcrumb={owner ? <HistoryBreadcrumb owner={owner} /> : undefined}
      actions={
        owner ? (
          <Button size="sm" kind="secondary" onClick={back}>
            Back
          </Button>
        ) : undefined
      }
    >
      {owner ? <EventHistoryScreen owner={owner} /> : <Missing />}
    </PageLayout>
  );
};

const DetailPage: FC = () => {
  const owner = useOwner();
  const [params] = useSearchParams();
  const raw = params.get('eventId');
  const eventId = raw && /^\d+$/.test(raw) ? Number(raw) : null;
  return (
    <PageLayout title="Event Tracking">
      {owner && eventId != null ? (
        <EventDetailScreen owner={owner} eventId={eventId} />
      ) : (
        <Missing />
      )}
    </PageLayout>
  );
};

/**
 * Event tracking, mounted at `/event-tracking/history/*` (route guard: RESULTS610EVENTTRACKHISTACTION;
 * `details` also RESULTS615EVENTTRACKDETACTION, routes/access.ts):
 * - index: RESULTS610 for `?type=O&openingId=<id>` or `?type=S&standardsId=<id>`
 * - `details?type=..&openingId|standardsId=..&eventId=<id>`: RESULTS615
 */
const EventHistoryRoutes: FC = () => (
  <Routes>
    <Route index element={<HistoryPage />} />
    <Route path="details" element={<DetailPage />} />
    <Route path="*" element={<Navigate to="." replace />} />
  </Routes>
);

export default EventHistoryRoutes;
