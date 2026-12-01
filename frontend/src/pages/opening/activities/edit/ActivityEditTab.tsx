import type { FC, ReactNode } from 'react';
import { Route, Routes, useParams, useSearchParams } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import NotAuthorized from '@/pages/opening/NotAuthorized';
import { CommentRoutes } from '@/pages/opening/comments/CommentRoutes';

import { SCREEN, typeOf } from './act317Rules';
import ActivityEditScreen from './ActivityEditScreen';

/** The screen's WebADE entry action (legacy security error otherwise). */
const Gate: FC<{ children: ReactNode }> = ({ children }) => {
  const { can } = useMe();
  return can(SCREEN) ? children : <NotAuthorized />;
};

/** `new?pl=COMPLETE|PLANNED` (legacy 315 Add Activity; no `pl` shows the Complete / Planned choice). */
const NewActivity: FC = () => {
  const [params] = useSearchParams();
  const type = typeOf(params.get('pl') ?? params.get('PL'));
  return <ActivityEditScreen key={`new-${type}`} atuId={null} type={type} />;
};

/** `:atuId` (legacy 315 Details `?PL=`: the screen derives the view from the activity itself). */
const ExistingActivity: FC = () => {
  const { atuId = '' } = useParams();
  const id = Number(atuId);
  if (!Number.isInteger(id) || id <= 0) return null;
  return <ActivityEditScreen key={id} atuId={id} type="" />;
};

/** RESULTS131/132 for the activity (legacy seeComments: source RSLT, the ATU id); Back returns to 317. */
const ActivityComments: FC = () => {
  const { atuId = '' } = useParams();
  const id = Number(atuId);
  if (!Number.isInteger(id)) return null;
  return <CommentRoutes owner={{ source: 'RSLT', activityTreatmentUnitId: id }} exitTo=".." />;
};

/**
 * RESULTS317 Maintain Activity Detail, mounted by the Activities tab (RESULTS315) at
 * `/openings/:openingId/activities/activity/*`:
 *
 * - `new?pl=COMPLETE|PLANNED`: a new activity
 * - `:atuId`: an activity (Back returns to `/openings/:openingId/activities`)
 * - `:atuId/comments/*`: RESULTS131/132 for the activity
 */
const ActivityEditTab: FC = () => (
  <Routes>
    <Route
      path="new"
      element={
        <Gate>
          <NewActivity />
        </Gate>
      }
    />
    <Route path=":atuId/comments/*" element={<ActivityComments />} />
    <Route
      path=":atuId"
      element={
        <Gate>
          <ExistingActivity />
        </Gate>
      }
    />
  </Routes>
);

export default ActivityEditTab;
