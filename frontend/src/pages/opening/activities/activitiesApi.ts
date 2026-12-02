import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** Legacy `sortOrder` select values. */
export type ActivitySort = 'COMPLETION_DATE' | 'DISTURBANCE_DATE';

/** One RESULTS315 row (backend Act315Row). Texts, '' for NULL. */
export interface ActivityRow {
  resultsInd: string;
  activityTreatmentUnitId: number;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvObjective: string;
  atuStartDate: string;
  completionDate: string;
  plannedDate: string;
  treatmentAmount: string;
  silvFundSrceCode: string;
  projectId: string;
  cmt: string;
  map: string;
  revisionCount: number;
}

/** RESULTS315 screen data (backend Act315List). */
export interface ActivityList {
  openingId: number;
  sortOrder: ActivitySort;
  trialComment: string;
  maxDisturbanceStartDate: string;
  maxDisturbanceEndDate: string;
  disturbanceRecordCount: number;
  forestCoverExistsInd: string;
  rows: ActivityRow[];
}

/** Backend Act315Summary: which screen an activity opens in. */
export interface ActivitySummary {
  activityTreatmentUnitId: number;
  openingId: number;
  silvBaseCode: string;
  resultsInd: string;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/activities`;

export async function getActivities(openingId: number, sort: ActivitySort): Promise<ActivityList> {
  const res = await apiFetch(`${base(openingId)}?sort=${encodeURIComponent(sort)}`);
  if (!res.ok) throw await toRuleFailure(res, 'The activities could not be loaded.');
  return (await res.json()) as ActivityList;
}

export async function getActivitySummary(
  openingId: number,
  atuId: number,
): Promise<ActivitySummary> {
  const res = await apiFetch(`${base(openingId)}/${encodeURIComponent(String(atuId))}/summary`);
  if (!res.ok) throw await toRuleFailure(res, 'The activity could not be found.');
  return (await res.json()) as ActivitySummary;
}

/** Row Delete; resolves to the re-read list (default sort, as legacy handleGet). */
export async function deleteActivity(
  openingId: number,
  atuId: number,
  req: { keyCheck: TombstoneKeyCheck | null; revisionCount: number },
): Promise<ActivityList> {
  const res = await apiFetch(`${base(openingId)}/${encodeURIComponent(String(atuId))}`, {
    method: 'DELETE',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The activity could not be deleted.');
  return (await res.json()) as ActivityList;
}
