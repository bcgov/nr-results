import { InlineNotification } from '@carbon/react';
import { useMemo, type FC } from 'react';
import { Navigate, Route, Routes, useSearchParams } from 'react-router-dom';

import PageLayout from '@/pages/PageLayout';

import EventDetailScreen from './EventDetailScreen';
import EventHistoryScreen from './EventHistoryScreen';
import { ownerFromQuery, type EventOwner } from './eventTrackingApi';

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

const HistoryPage: FC = () => {
  const owner = useOwner();
  return owner ? <EventHistoryScreen owner={owner} /> : <Missing />;
};

const DetailPage: FC = () => {
  const owner = useOwner();
  const [params] = useSearchParams();
  const raw = params.get('eventId');
  const eventId = raw && /^\d+$/.test(raw) ? Number(raw) : null;
  return owner && eventId != null ? (
    <EventDetailScreen owner={owner} eventId={eventId} />
  ) : (
    <Missing />
  );
};

/**
 * Event tracking, mounted at `/event-tracking/history/*` (route guard: RESULTS610EVENTTRACKHISTACTION;
 * `details` also RESULTS615EVENTTRACKDETACTION, routes/access.ts):
 * - index: RESULTS610 for `?type=O&openingId=<id>` or `?type=S&standardsId=<id>`
 * - `details?type=..&openingId|standardsId=..&eventId=<id>`: RESULTS615
 */
const EventHistoryRoutes: FC = () => (
  <PageLayout title="Event Tracking">
    <Routes>
      <Route index element={<HistoryPage />} />
      <Route path="details" element={<DetailPage />} />
      <Route path="*" element={<Navigate to="." replace />} />
    </Routes>
  </PageLayout>
);

export default EventHistoryRoutes;
