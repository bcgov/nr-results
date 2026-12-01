import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** One opening row of RESULTS210 (backend AmalgamationView.OpeningRow); legacy display strings. */
export interface AmalgamationOpeningRow {
  openingId: number;
  grossArea: string | null;
  actHarvStartDt: string | null;
  phDeclaredDt: string | null;
  rgDeclaredDt: string | null;
  fgDeclaredDt: string | null;
  /** Y / N on the list rows, null on the new-opening row. */
  primaryInd: string | null;
}

export interface AmalgamationPreApproval {
  resultsInboxPreviewId: number;
  previewerUserid: string | null;
  datePreviewed: string | null;
  previewerComment: string | null;
}

/** RESULTS210 Amalgamation Submission View (backend AmalgamationView). */
export interface AmalgamationView {
  amalgamationId: number;
  newOpeningId: number;
  submittedBy: string | null;
  submissionDate: string | null;
  xmlSubmission: string | null;
  orgUnitNo: number | null;
  orgUnitCode: string | null;
  orgUnitName: string | null;
  openingStatusCode: string | null;
  newOpening: AmalgamationOpeningRow;
  amalgamatedOpenings: AmalgamationOpeningRow[];
  preApproval: AmalgamationPreApproval | null;
  buttons: { approveEnabled: boolean; notApproveEnabled: boolean; preApproveVisible: boolean };
}

export interface DecisionResult {
  messages: { kind: 'INFO' | 'ERROR'; text: string }[];
}

const base = (id: number | string) => `/v1/results/amalgamations/${encodeURIComponent(String(id))}`;

const JSON_HEADERS = { 'Content-Type': 'application/json' };

export async function getAmalgamation(id: number | string): Promise<AmalgamationView> {
  const res = await apiFetch(base(id));
  if (!res.ok) throw await toRuleFailure(res, 'The amalgamation could not be loaded.');
  return (await res.json()) as AmalgamationView;
}

/** Approve (legacy RESULTS_210_AMALG_APP APPROVE). */
export async function approveAmalgamation(id: number | string): Promise<DecisionResult> {
  const res = await apiFetch(`${base(id)}/approve`, { method: 'POST' });
  if (!res.ok) throw await toRuleFailure(res, 'The amalgamation could not be approved.');
  return (await res.json()) as DecisionResult;
}

/** Not Approve (legacy REJECT) with the required reason. */
export async function rejectAmalgamation(
  id: number | string,
  rejectNote: string,
): Promise<DecisionResult> {
  const res = await apiFetch(`${base(id)}/reject`, {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({ rejectNote }),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The amalgamation could not be rejected.');
  return (await res.json()) as DecisionResult;
}

/** Pre-Approve (legacy RESULTS_INBOX_PREVIEW_PKG SAVE); returns the refreshed view. */
export async function preApproveAmalgamation(
  id: number | string,
  comment: string,
): Promise<AmalgamationView> {
  const res = await apiFetch(`${base(id)}/pre-approve`, {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify({ comment }),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The amalgamation could not be pre-approved.');
  return (await res.json()) as AmalgamationView;
}
