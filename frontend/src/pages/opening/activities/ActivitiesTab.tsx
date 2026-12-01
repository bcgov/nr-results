import { SkeletonText } from '@carbon/react';
import { useEffect, useState, type FC, type ReactNode } from 'react';
import { Navigate, Route, Routes, useParams } from 'react-router-dom';

import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import NotAuthorized from '@/pages/opening/NotAuthorized';
import { useOpening } from '@/context/opening/useOpening';
import { CommentRoutes } from '@/pages/opening/comments/CommentRoutes';

import ActivitiesScreen from './ActivitiesScreen';
import { getActivitySummary } from './activitiesApi';
import { A316, detailsPath } from './activityButtons';
import DisturbanceScreen from './DisturbanceScreen';
import ActivityEditTab from './edit/ActivityEditTab';

/** A sub-screen whose WebADE entry action the user lacks (legacy security error). */
const Gate: FC<{ action: string; children: ReactNode }> = ({ action, children }) => {
  const { can } = useMe();
  return can(action) ? children : <NotAuthorized />;
};

/**
 * `:atuId`: loads the activity and replaces the URL with its screen, as legacy 315 Details chose it (DN to
 * RESULTS316, anything else to RESULTS317). The RESULTS105 search links here.
 */
export const AtuResolver: FC = () => {
  const { openingId } = useOpening();
  const { atuId = '' } = useParams();
  const id = /^\d+$/.test(atuId) ? Number(atuId) : null;
  const [target, setTarget] = useState<string | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);

  useEffect(() => {
    if (openingId == null || id == null) return;
    let live = true;
    getActivitySummary(openingId, id)
      .then((s) => {
        if (live) setTarget(detailsPath(openingId, s));
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      });
    return () => {
      live = false;
    };
  }, [openingId, id]);

  if (openingId == null) return null;
  if (id == null) return <Navigate to={`/openings/${openingId}/activities`} replace />;
  if (target) return <Navigate to={target} replace />;
  if (failure) return <RuleErrorNotification failure={failure} />;
  return <SkeletonText paragraph lineCount={3} />;
};

/** RESULTS131/132 for the opening's trial comments (legacy seeTrialComments: source OPEN, type SXTRIAL). */
const TrialCommentRoutes: FC = () => {
  const { openingId } = useOpening();
  return (
    <CommentRoutes owner={{ source: 'OPEN' }} exitTo={`/openings/${openingId ?? ''}/activities`} />
  );
};

/** RESULTS131/132 for one activity (legacy seeComments: source RSLT); Back returns to `exit(atuId)`. */
const AtuCommentRoutes: FC<{ exit: (openingId: number, atuId: number) => string }> = ({ exit }) => {
  const { openingId } = useOpening();
  const { atuId = '' } = useParams();
  const id = Number(atuId);
  if (openingId == null || !Number.isInteger(id)) return null;
  return (
    <CommentRoutes
      owner={{ source: 'RSLT', activityTreatmentUnitId: id }}
      exitTo={exit(openingId, id)}
    />
  );
};

const toList = (openingId: number) => `/openings/${openingId}/activities`;
const toDisturbance = (openingId: number, atuId: number) =>
  `/openings/${openingId}/activities/disturbance/${atuId}`;

/**
 * The "activities" opening tab (register in pages/opening/tabScreens.ts as `activities: ActivitiesTab`), mounted
 * at `/openings/:openingId/activities/*`:
 *
 * - `` (index): RESULTS315
 * - `:atuId`: resolver to `disturbance/:atuId` (base DN) or `activity/:atuId`
 * - `disturbance/new`, `disturbance/:atuId`: RESULTS316; `disturbance/:atuId/comments/*`: its RSLT comments
 * - `activity/*`: RESULTS317 (`edit/ActivityEditTab`)
 * - `comments/trial/*`: SXTRIAL opening comments; `comments/:atuId/*`: RSLT comments of a listed activity
 */
const ActivitiesTab: FC = () => (
  <Routes>
    <Route index element={<ActivitiesScreen />} />
    <Route
      path="disturbance/new"
      element={
        <Gate action={A316}>
          <DisturbanceScreen />
        </Gate>
      }
    />
    <Route
      path="disturbance/:atuId/comments/*"
      element={<AtuCommentRoutes exit={toDisturbance} />}
    />
    <Route
      path="disturbance/:atuId"
      element={
        <Gate action={A316}>
          <DisturbanceScreen />
        </Gate>
      }
    />
    <Route path="activity/*" element={<ActivityEditTab />} />
    <Route path="comments/trial/*" element={<TrialCommentRoutes />} />
    <Route path="comments/:atuId/*" element={<AtuCommentRoutes exit={toList} />} />
    <Route path=":atuId" element={<AtuResolver />} />
    <Route path="*" element={<ActivitiesScreen />} />
  </Routes>
);

export default ActivitiesTab;
