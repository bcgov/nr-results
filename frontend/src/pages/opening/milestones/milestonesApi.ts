import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** One milestone comment (backend Ms325Views.Comment). */
export interface MilestoneComment {
  commentId: number;
  /** YYYY-MM-DD */
  commentDate: string;
  commentText: string;
  updateUserid: string;
  revisionCount: number;
}

/**
 * One grid row (backend Ms325Views.Row, legacy RESULTS_325_MILESTONES.GET). Texts are '' for NULL; an SU
 * without milestones has '' milestone fields and a null revision count.
 */
export interface MilestoneRow {
  stockingStandardUnitId: number;
  standardsUnitId: string;
  netArea: string;
  silvMilestoneType: string;
  silvMilestone: string;
  earlyOffsetYears: string;
  lateOffsetYears: string;
  dueEarlyDate: string;
  dueLateDate: string;
  /** "Due Early" cell: the YYYY-MM date or else the early offset years. */
  dueEarly: string;
  dueLate: string;
  declaredDate: string;
  declaredUserid: string;
  submissionDate: string;
  extentFeasibleDeclaredInd: string;
  /** 'Yes' / 'No'. */
  commentInd: string;
  updateFcExistInd: string;
  revisionCount: number | null;
  /** Results325ButtonManager.getUpdateIsEnabled (server-computed). */
  updateEnabled: boolean;
  /** getUndeclareIsEnabled (server-computed). */
  undeclareEnabled: boolean;
  comments: MilestoneComment[];
}

export interface MilestonesScreen {
  openingId: number;
  complianceDateInd: string;
  /** Save / Cancel apart from "a row is selected" (legacy getSaveDisabled). */
  saveAllowed: boolean;
  /** Opening RET: the Declared Date is read-only. */
  declaredDateDisabled: boolean;
  rows: MilestoneRow[];
}

/** A new (no commentId) or changed comment saved with the milestone. */
export interface CommentInput {
  commentId: number | null;
  revisionCount: number | null;
  commentText: string;
}

export interface DeclareRequest {
  keyCheck: TombstoneKeyCheck | null;
  openingRevisionCount: number | null;
  stockingStandardUnitId: number;
  silvMilestoneType: string;
  revisionCount: number;
  declaredDate: string;
  extentFeasibleDeclaredInd: string;
  /** The RESULTS326 confirmation was given (the server refuses the save without it). */
  authorized: boolean;
  comments: CommentInput[];
}

export interface UndeclareRequest {
  keyCheck: TombstoneKeyCheck | null;
  openingRevisionCount: number | null;
  stockingStandardUnitId: number;
  silvMilestoneType: string;
  revisionCount: number;
  undeclareReason: string;
}

/** Legacy AuthorizationToken: (opening id, licence number, user id). */
export interface AuthorizationToken {
  openingId: string;
  licenceNumber: string;
  userId: string;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/milestones`;

const json = (method: string, body?: unknown): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: body === undefined ? undefined : JSON.stringify(body),
});

export async function getMilestones(openingId: number): Promise<MilestonesScreen> {
  const res = await apiFetch(base(openingId));
  if (!res.ok) throw await toRuleFailure(res, 'The milestones could not be loaded.');
  return (await res.json()) as MilestonesScreen;
}

export async function authorizeMilestones(openingId: number): Promise<AuthorizationToken> {
  const res = await apiFetch(`${base(openingId)}/authorization`, json('POST'));
  if (!res.ok) throw await toRuleFailure(res, 'The authorization could not be recorded.');
  return (await res.json()) as AuthorizationToken;
}

export async function declareMilestone(
  openingId: number,
  req: DeclareRequest,
): Promise<MilestonesScreen> {
  const res = await apiFetch(base(openingId), json('PUT', req));
  if (!res.ok) throw await toRuleFailure(res, 'The milestone could not be saved.');
  return (await res.json()) as MilestonesScreen;
}

export async function undeclareMilestone(
  openingId: number,
  req: UndeclareRequest,
): Promise<MilestonesScreen> {
  const res = await apiFetch(`${base(openingId)}/undeclare`, json('POST', req));
  if (!res.ok) throw await toRuleFailure(res, 'The milestone could not be undeclared.');
  return (await res.json()) as MilestonesScreen;
}

/**
 * Legacy kept one authorization token in the HTTP session
 * (`results325MilestoneForm.authorizationToken`); here it lives in sessionStorage for the browser session.
 */
export const TOKEN_KEY = 'results.ms325.authorizationToken';

export function readToken(): AuthorizationToken | null {
  try {
    const raw = sessionStorage.getItem(TOKEN_KEY);
    return raw ? (JSON.parse(raw) as AuthorizationToken) : null;
  } catch {
    return null;
  }
}

export function storeToken(token: AuthorizationToken): void {
  try {
    sessionStorage.setItem(TOKEN_KEY, JSON.stringify(token));
  } catch {
    // storage unavailable: the user is asked again next time
  }
}

/** results325Milestones.jsp showAuthorizeWindow: the token matches the opening, licence and user. */
export function tokenMatches(
  token: AuthorizationToken | null,
  openingId: string,
  licenceNumber: string,
  userId: string,
): boolean {
  return (
    token != null &&
    token.openingId === openingId &&
    token.licenceNumber === licenceNumber &&
    token.userId === userId
  );
}
