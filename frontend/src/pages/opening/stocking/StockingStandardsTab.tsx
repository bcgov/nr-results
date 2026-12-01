import type { FC, ReactNode } from 'react';
import { Route, Routes, useParams } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import NotAuthorized from '@/pages/opening/NotAuthorized';
import { useOpening } from '@/context/opening/useOpening';
import { CommentRoutes } from '@/pages/opening/comments/CommentRoutes';

import AmendmentTab from './amendment/AmendmentTab';
import SuEditTab from './edit/SuEditTab';
import StdsHistoryDetailScreen from './history/StdsHistoryDetailScreen';
import StdsHistoryScreen from './history/StdsHistoryScreen';
import { A313, A314 } from './stockingButtons';
import StockingStandardsScreen from './StockingStandardsScreen';

/** A sub-screen whose WebADE entry action the user lacks (legacy security error). */
const Gate: FC<{ action: string; children: ReactNode }> = ({ action, children }) => {
  const { can } = useMe();
  return can(action) ? children : <NotAuthorized />;
};

/**
 * RESULTS131/132 for one SU (legacy 310 seeComments: source SU, the SU id; the list opened from
 * 310 drops the MILSTONE type). Back returns to 310 on the same SU.
 */
const SuCommentRoutes: FC = () => {
  const { openingId } = useOpening();
  const { stockingStandardUnitId = '' } = useParams();
  const id = Number(stockingStandardUnitId);
  if (!Number.isInteger(id)) return null;
  return (
    <CommentRoutes
      owner={{ source: 'SU', stockingStandardUnitId: id }}
      exitTo={`/openings/${openingId ?? ''}/stocking-standards?suId=${id}`}
      excludeMilestone
    />
  );
};

/** RESULTS313 (index) and RESULTS314 (`:eventId?suId=`), each behind its screen entry action. */
const HistoryRoutes: FC = () => (
  <Routes>
    <Route
      index
      element={
        <Gate action={A313}>
          <StdsHistoryScreen />
        </Gate>
      }
    />
    <Route
      path=":eventId"
      element={
        <Gate action={A314}>
          <StdsHistoryDetailScreen />
        </Gate>
      }
    />
  </Routes>
);

/**
 * The "stocking-standards" opening tab (register in pages/opening/tabScreens.ts as
 * `'stocking-standards': StockingStandardsTab`), mounted at `/openings/:openingId/stocking-standards/*`:
 *
 * - `` (index): RESULTS310 (`?suId=<STOCKING_STANDARD_UNIT_ID>` or `?su=<SU label>` picks the SU)
 * - `edit?suId=&mode=`: RESULTS311 (mode correction | variation | minor | siteplan; Correction
 *   without `suId` adds the first SU of an opening that has none)
 * - `amendment?suId=`: RESULTS312
 * - `comments/:stockingStandardUnitId/*`: RESULTS131/132 for the SU
 * - `history`: RESULTS313; `history/:eventId?suId=`: RESULTS314
 */
const StockingStandardsTab: FC = () => (
  <Routes>
    <Route path="edit/*" element={<SuEditTab />} />
    <Route path="amendment/*" element={<AmendmentTab />} />
    <Route path="comments/:stockingStandardUnitId/*" element={<SuCommentRoutes />} />
    <Route path="history/*" element={<HistoryRoutes />} />
    <Route path="*" element={<StockingStandardsScreen />} />
  </Routes>
);

export default StockingStandardsTab;
