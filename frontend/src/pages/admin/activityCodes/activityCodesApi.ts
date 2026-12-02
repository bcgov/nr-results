import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** Legacy RESULTS510 action; buttons are `${A510}/<label>` (RESULTS_SYSTEM_ADMIN only). */
export const A510 = 'RESULTS510ACTIVITYMAINTACTION';

/** One SILV_ACTIVITY_XREF row (backend Act510Xref). */
export interface Xref {
  silvActivityXrefId: number;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvActivityMeasureCode: string;
  /** As Oracle printed the number, e.g. "1.5". */
  estimatedUnitCost: string;
  description: string;
  revisionCount: number;
}

export interface XrefList {
  silvBaseCode: string;
  silvTechniqueCode: string;
  rows: Xref[];
}

export interface XrefSaveRequest {
  silvActivityXrefId: number | null;
  revisionCount: number | null;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvActivityMeasureCode: string;
  estimatedUnitCost: string;
  /** The Go criteria the list is re-read with after the save. */
  searchBaseCode: string;
  searchTechniqueCode: string;
}

const BASE = '/v1/results/admin/activity-codes';

export async function listXrefs(baseCode: string, techniqueCode: string): Promise<XrefList> {
  const q = new URLSearchParams({ baseCode, techniqueCode });
  const res = await apiFetch(`${BASE}?${q.toString()}`);
  if (!res.ok) throw await toRuleFailure(res, 'The activity codes could not be loaded.');
  return (await res.json()) as XrefList;
}

export async function saveXref(req: XrefSaveRequest): Promise<XrefList> {
  const res = await apiFetch(BASE, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The activity code could not be saved.');
  return (await res.json()) as XrefList;
}
