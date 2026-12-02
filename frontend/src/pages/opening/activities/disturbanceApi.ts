import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** RESULTS316 screen data (backend Dist316Screen). Texts, '' for NULL. */
export interface Disturbance {
  activityTreatmentUnitId: number | null;
  activityLicenseeId: string;
  silvBaseCode: string;
  silvBaseCodeDesc: string;
  silvTechniqueCode: string;
  silvSystemCode: string;
  silvSystemVariantCode: string;
  silvCutPhaseCode: string;
  drForestFileId: string;
  drCuttingPermitId: string;
  drCutBlockId: string;
  disturbanceStartDate: string;
  atuCompletionDate: string;
  treatmentAmount: string;
  resultsInd: string;
  disturbanceCode: string;
  disturbanceCompletedInd: string;
  commentsInd: string;
  mapImageInd: string;
  revisionCount: number | null;
  openingRevisionCount: number | null;
  disturbanceRecordCount: number;
  forestCoverExistsInd: string;
  /** Legacy `results.web.warning.disturb.notfound`. */
  notFoundWarning: boolean;
}

/** The editable fields (backend Dist316SaveRequest). */
export interface DisturbanceFields {
  activityLicenseeId: string;
  silvSystemCode: string;
  silvSystemVariantCode: string;
  silvCutPhaseCode: string;
  disturbanceStartDate: string;
  atuCompletionDate: string;
  treatmentAmount: string;
  drForestFileId: string;
  drCuttingPermitId: string;
  drCutBlockId: string;
  disturbanceCode: string;
  disturbanceCompletedInd: string;
}

export interface DisturbanceSaveRequest extends DisturbanceFields {
  keyCheck: TombstoneKeyCheck | null;
  revisionCount: number | null;
  openingRevisionCount: number | null;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/disturbances`;

async function read(path: string): Promise<Disturbance> {
  const res = await apiFetch(path);
  if (!res.ok) throw await toRuleFailure(res, 'The disturbance could not be loaded.');
  return (await res.json()) as Disturbance;
}

/** Add Disturbance: blank, with the prime licence defaults. */
export const newDisturbance = (openingId: number) => read(`${base(openingId)}/new`);

export const getDisturbance = (openingId: number, atuId: number) =>
  read(`${base(openingId)}/${encodeURIComponent(String(atuId))}`);

/** Save: POST when new (atuId null), PUT otherwise; resolves to the re-read disturbance. */
export async function saveDisturbance(
  openingId: number,
  atuId: number | null,
  req: DisturbanceSaveRequest,
): Promise<Disturbance> {
  const res = await apiFetch(
    atuId == null ? base(openingId) : `${base(openingId)}/${encodeURIComponent(String(atuId))}`,
    {
      method: atuId == null ? 'POST' : 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(req),
    },
  );
  if (!res.ok) throw await toRuleFailure(res, 'The disturbance could not be saved.');
  return (await res.json()) as Disturbance;
}

export async function deleteDisturbance(
  openingId: number,
  atuId: number,
  req: {
    keyCheck: TombstoneKeyCheck | null;
    revisionCount: number | null;
    openingRevisionCount: number | null;
  },
): Promise<void> {
  const res = await apiFetch(`${base(openingId)}/${encodeURIComponent(String(atuId))}`, {
    method: 'DELETE',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The disturbance could not be deleted.');
}
