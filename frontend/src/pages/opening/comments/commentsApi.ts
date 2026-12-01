import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** Legacy WebADE actions of the comment screens (ACTION_LNK grants). */
export const A130 = 'RESULTS130COMMENTSUMMARYACTION';
export const A130_LIST = 'RESULTS130COMMENTSUMMARYACTION/commentList';
export const A131 = 'RESULTS131COMMENTLISTACTION';
export const A131_GO = 'RESULTS131COMMENTLISTACTION/Go';
export const A131_ADD = 'RESULTS131COMMENTLISTACTION/Add New';
export const A131_DETAILS = 'RESULTS131COMMENTLISTACTION/Details';
export const A132 = 'RESULTS132COMMENTEDITORACTION';
export const A132_SAVE = 'RESULTS132COMMENTEDITORACTION/Save';
export const A132_ADD = 'RESULTS132COMMENTEDITORACTION/Add New';
export const A132_DELETE = 'RESULTS132COMMENTEDITORACTION/Delete';
export const A132_CANCEL = 'RESULTS132COMMENTEDITORACTION/Cancel';

/**
 * What the comments belong to (backend opening.comment.CommentOwner), besides
 * the opening in the URL: `OPEN` (opening), `SU` (standards unit, with
 * `silvMilestoneType` for MILSTONE milestone comments) or `RSLT` (activity);
 * or `PROJ` (a silviculture project, `silvicultureProjectId`; no opening, the
 * `/projects/:id/comments` endpoints).
 */
export interface CommentOwner {
  source: 'OPEN' | 'SU' | 'RSLT' | 'PROJ';
  stockingStandardUnitId?: number;
  activityTreatmentUnitId?: number;
  silvMilestoneType?: string;
  silvicultureProjectId?: number;
}

/** The read-only header of RESULTS130/131/132 (backend CommentHeader); '' for none. */
export interface CommentHeader {
  orgDescription: string;
  clientNumber: string;
  clientLocn: string;
  clientName: string;
  openingId: string;
  openingNo: string;
  forestFileId: string;
  cuttingPermitId: string;
  cutBlockId: string;
  openCategory: string;
  status: string;
  openingLocnName: string;
  standardsUnitId: string;
  projectId: string;
}

export interface CommentTypeIndicator {
  type: string;
  description: string;
  /** 'Yes' or 'No' (the legacy link text). */
  commentInd: string;
}

export interface CommentSummary {
  header: CommentHeader;
  types: CommentTypeIndicator[];
}

export interface CommentRow {
  commentId: number;
  type: string;
  /** YYYY-MM-DD */
  commentDate: string;
  commentText: string;
}

export interface CommentListView {
  header: CommentHeader;
  source: string;
  type: string | null;
  /** Status is Retired / Amalgamate: Add New disabled. */
  statusLocked: boolean;
  rows: CommentRow[];
}

export interface CommentDetail {
  header: CommentHeader;
  source: string;
  type: string;
  typeDescription: string;
  silvMilestoneType: string | null;
  commentId: number | null;
  commentDate: string | null;
  updateUserid: string | null;
  commentText: string | null;
  revisionCount: number | null;
  statusLocked: boolean;
}

const base = (openingId: number, owner?: CommentOwner) =>
  owner?.source === 'PROJ'
    ? `/v1/results/projects/${encodeURIComponent(String(owner.silvicultureProjectId ?? ''))}/comments`
    : `/v1/results/openings/${encodeURIComponent(String(openingId))}/comments`;

function ownerQuery(owner: CommentOwner, type?: string | null): string {
  const p = new URLSearchParams({ source: owner.source });
  if (type) p.set('type', type);
  if (owner.stockingStandardUnitId != null)
    p.set('stockingStandardUnitId', String(owner.stockingStandardUnitId));
  if (owner.activityTreatmentUnitId != null)
    p.set('activityTreatmentUnitId', String(owner.activityTreatmentUnitId));
  if (owner.silvMilestoneType) p.set('silvMilestoneType', owner.silvMilestoneType);
  return p.toString();
}

async function json<T>(res: Response, fallback: string): Promise<T> {
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

/** RESULTS130 Comment Summary. */
export async function getCommentSummary(openingId: number): Promise<CommentSummary> {
  return json(
    await apiFetch(`${base(openingId)}/summary`),
    'The comment summary could not be loaded.',
  );
}

/** RESULTS131 Go (and the auto-load on entry). */
export async function listComments(
  openingId: number,
  owner: CommentOwner,
  type: string | null,
): Promise<CommentListView> {
  return json(
    await apiFetch(`${base(openingId, owner)}?${ownerQuery(owner, type)}`),
    'The comments could not be loaded.',
  );
}

/** RESULTS131/132 Add New: validates the type, returns a blank editor. */
export async function newComment(
  openingId: number,
  owner: CommentOwner,
  type: string | null,
): Promise<CommentDetail> {
  return json(
    await apiFetch(`${base(openingId, owner)}/new?${ownerQuery(owner, type)}`),
    'A new comment could not be started.',
  );
}

/** RESULTS131 Details / RESULTS132. */
export async function getComment(
  openingId: number,
  owner: CommentOwner,
  type: string,
  commentId: number,
): Promise<CommentDetail> {
  return json(
    await apiFetch(`${base(openingId, owner)}/${commentId}?${ownerQuery(owner, type)}`),
    'The comment could not be loaded.',
  );
}

/** RESULTS132 Save: ADD when `commentId` is null, else CHANGE with the loaded revision. */
export async function saveComment(
  openingId: number,
  owner: CommentOwner,
  type: string,
  commentId: number | null,
  revisionCount: number | null,
  commentText: string,
): Promise<CommentDetail> {
  const body = JSON.stringify({ ...owner, type, revisionCount, commentText });
  const res = await apiFetch(
    commentId == null ? base(openingId, owner) : `${base(openingId, owner)}/${commentId}`,
    {
      method: commentId == null ? 'POST' : 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body,
    },
  );
  return json(res, 'The comment could not be saved.');
}

/** RESULTS132 Delete. */
export async function deleteComment(
  openingId: number,
  owner: CommentOwner,
  type: string,
  commentId: number,
): Promise<void> {
  const res = await apiFetch(`${base(openingId, owner)}/${commentId}?${ownerQuery(owner, type)}`, {
    method: 'DELETE',
  });
  if (!res.ok) throw await toRuleFailure(res, 'The comment could not be deleted.');
}
