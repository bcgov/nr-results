import type { FC, ReactNode } from 'react';
import { Route, Routes, useParams } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import NotAuthorized from '@/pages/opening/NotAuthorized';
import { useOpening } from '@/context/opening/useOpening';
import { CommentRoutes } from '@/pages/opening/comments/CommentRoutes';

import ForestCoverEditScreen from './edit/ForestCoverEditScreen';
import ForestCoverDetailScreen from './ForestCoverDetailScreen';
import ForestCoverHistoryScreen from './ForestCoverHistoryScreen';
import ForestCoverSummaryScreen from './ForestCoverSummaryScreen';
import { A321, A329, detailPath } from './forestCoverNav';

/** A sub-screen whose WebADE entry action the user lacks (legacy security error). */
const Gate: FC<{ action: string; children: ReactNode }> = ({ action, children }) => {
  const { can } = useMe();
  return can(action) ? children : <NotAuthorized />;
};

/**
 * RESULTS131/132 from the 321 "Comments" link (legacy seeComments: source OPEN, no type). Back
 * returns to RESULTS321 on the same polygon.
 */
const PolygonCommentRoutes: FC = () => {
  const { openingId } = useOpening();
  const { forestCoverId = '' } = useParams();
  const id = Number(forestCoverId);
  if (openingId == null || !Number.isInteger(id)) return null;
  return (
    <CommentRoutes
      owner={{ source: 'OPEN' }}
      exitTo={detailPath(openingId, { forestCoverId: id })}
    />
  );
};

/**
 * The "forest-cover" opening tab (registered in pages/opening/tabScreens.ts), mounted at
 * `/openings/:openingId/forest-cover/*`:
 *
 * - `` (index): RESULTS320 Forest Cover Summary
 * - `detail?forestCoverId=&landStatusDate=YYYY-MM-DD`: RESULTS321 (the 330 / 329 Details contract)
 * - `edit?forestCoverId=` and `edit/new`: RESULTS328 (ForestCoverEditScreen reads its own params)
 * - `history`: RESULTS329
 * - `comments/*`: RESULTS131/132 from the 320 Comments link (opening comments, FORCOVER list)
 * - `detail/:forestCoverId/comments/*`: RESULTS131/132 from the 321 Comments link
 */
const ForestCoverTab: FC = () => (
  <Routes>
    <Route index element={<ForestCoverSummaryScreen />} />
    <Route
      path="detail"
      element={
        <Gate action={A321}>
          <ForestCoverDetailScreen />
        </Gate>
      }
    />
    <Route path="detail/:forestCoverId/comments/*" element={<PolygonCommentRoutes />} />
    <Route path="edit" element={<ForestCoverEditScreen />} />
    <Route path="edit/new" element={<ForestCoverEditScreen />} />
    <Route
      path="history"
      element={
        <Gate action={A329}>
          <ForestCoverHistoryScreen />
        </Gate>
      }
    />
    <Route path="comments/*" element={<CommentRoutes owner={{ source: 'OPEN' }} exitTo=".." />} />
    <Route path="*" element={<ForestCoverSummaryScreen />} />
  </Routes>
);

export default ForestCoverTab;
