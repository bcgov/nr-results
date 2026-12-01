import { useMemo, type FC, type ReactNode } from 'react';
import { Navigate, Route, Routes, useLocation, useParams } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import NotAuthorized from '@/pages/opening/NotAuthorized';

import CommentEditorScreen from './CommentEditorScreen';
import CommentListScreen from './CommentListScreen';
import { CommentNavContext, type CommentNav, type CommentScope } from './commentNav';
import { A130, A131, A132, type CommentOwner } from './commentsApi';
import CommentSummaryScreen from './CommentSummaryScreen';
import './comments.scss';

/** A screen whose WebADE entry action the user lacks (legacy security error). */
const Gate: FC<{ action: string; children: ReactNode }> = ({ action, children }) => {
  const { can } = useMe();
  return can(action) ? children : <NotAuthorized />;
};

/** `to` against the mount point: absolute as is, else `..` / `.` / names segment by segment. */
function resolveFrom(base: string, to: string): string {
  if (to.startsWith('/')) return to;
  const parts = base.split('/').filter(Boolean);
  for (const seg of to.split('/')) {
    if (seg === '..') parts.pop();
    else if (seg && seg !== '.') parts.push(seg);
  }
  return `/${parts.join('/')}`;
}

export interface CommentRoutesProps {
  /** The comment owner besides the opening in the URL. */
  owner: CommentOwner;
  /** Where Back from the first screen goes: absolute, or relative to the mount point (`..`). */
  exitTo: string;
  /** Start at the RESULTS130 summary (opening comments only). */
  summary?: boolean;
  /** Drop MILSTONE from the type list (legacy: list entered from RESULTS310). */
  excludeMilestone?: boolean;
  /** Outside the opening shell (project comments): the API id and the write fence. */
  scope?: CommentScope;
}

/**
 * The comment screens RESULTS130 / 131 / 132 as nested routes. Mount under a
 * splat route of an opening tab, e.g. `<Route path="comments/*" element={...} />`:
 *
 * - `` (index): RESULTS130 summary when `summary`, else straight to the list
 * - `list?type=X`: RESULTS131
 * - `new?type=X`: RESULTS132 blank editor (Add New)
 * - `:commentId?type=X`: RESULTS132 for one comment
 *
 * Renders inside the opening shell (the opening id and `canUpdate` come from `useOpening()`), or anywhere
 * with a `scope` (project comments, `owner.source` PROJ).
 */
export const CommentRoutes: FC<CommentRoutesProps> = ({
  owner,
  exitTo,
  summary = false,
  excludeMilestone = false,
  scope,
}) => {
  // The mount point: the URL without the part matched by this route's splat.
  const { pathname } = useLocation();
  const splat = useParams()['*'] ?? '';
  const base = (splat ? pathname.slice(0, pathname.length - splat.length) : pathname).replace(
    /\/+$/,
    '',
  );
  const exit = resolveFrom(base, exitTo);
  const {
    source,
    stockingStandardUnitId,
    activityTreatmentUnitId,
    silvMilestoneType,
    silvicultureProjectId,
  } = owner;
  const scopeId = scope?.openingId;
  const scopeCanUpdate = scope?.canUpdate;
  const hasScope = scope !== undefined;
  const nav = useMemo<CommentNav>(
    () => ({
      base,
      exitTo: exit,
      summary,
      excludeMilestone,
      owner: {
        source,
        stockingStandardUnitId,
        activityTreatmentUnitId,
        silvMilestoneType,
        silvicultureProjectId,
      },
      scope: hasScope ? { openingId: scopeId ?? null, canUpdate: !!scopeCanUpdate } : undefined,
    }),
    [
      base,
      exit,
      summary,
      excludeMilestone,
      source,
      stockingStandardUnitId,
      activityTreatmentUnitId,
      silvMilestoneType,
      silvicultureProjectId,
      hasScope,
      scopeId,
      scopeCanUpdate,
    ],
  );
  return (
    <CommentNavContext value={nav}>
      <Routes>
        <Route
          index
          element={
            summary ? (
              <Gate action={A130}>
                <CommentSummaryScreen />
              </Gate>
            ) : (
              <Navigate to="list" replace />
            )
          }
        />
        <Route
          path="list"
          element={
            <Gate action={A131}>
              <CommentListScreen />
            </Gate>
          }
        />
        <Route
          path=":commentId"
          element={
            <Gate action={A132}>
              <CommentEditorScreen />
            </Gate>
          }
        />
      </Routes>
    </CommentNavContext>
  );
};

/**
 * Opening comments (301 "Opening Comments" -> RESULTS130). Mount in the
 * Opening Inquiry screen: `<Route path="comments/*" element={<OpeningCommentRoutes />} />`
 * so the screens live at `/openings/:openingId/inquiry/comments/*`; Back from
 * the summary returns to the inquiry.
 */
export const OpeningCommentRoutes: FC = () => (
  <CommentRoutes owner={{ source: 'OPEN' }} exitTo=".." summary />
);

export default OpeningCommentRoutes;
