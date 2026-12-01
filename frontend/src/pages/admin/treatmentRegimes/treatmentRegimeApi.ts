import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { BecFields } from '@/services/bgcSearch';

/** Legacy screen actions; buttons are `${SCREEN}/<label>`. */
export const A530 = 'RESULTS530TREATMENTREGIMEACTION';
export const A531 = 'RESULTS531TREATMENTREGIMEDETAILSACTION';

/** One regime of the RESULTS530 list (backend Trt530Regime). */
export interface Regime extends BecFields {
  treatmentRegimeId: number;
  treatmentRegimeName: string;
  orgUnitNo: number | null;
  /** 'Y' when the regime has activities (Delete disabled). */
  hasActivityInd: string;
  revisionCount: number;
}

export interface RegimeList {
  orgUnitNo: number;
  regimes: Regime[];
  /** Ministry user and (System Admin or district jurisdiction over the org unit). */
  canMaintain: boolean;
}

export interface RegimeActivity {
  treatmentRegimeActivityId: number;
  treatmentRegimeId: number;
  activityStartOffsetYears: number | null;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvObjectiveCode1: string;
  silvObjectiveCode2: string;
  silvObjectiveCode3: string;
  revisionCount: number;
  estimatedUnitCost: string;
  plannedDate: string;
}

export interface RegimeDetails extends BecFields {
  treatmentRegimeId: number;
  treatmentRegimeName: string;
  orgUnitNo: number | null;
  orgUnitDesc: string;
  revisionCount: number;
  openingId: number | null;
  disturbanceStartDate: string;
  disturbanceCompletionDate: string;
  /** The Over-ride Activation Date the planned dates were calculated with. */
  overrideActivationDate: string;
  activities: RegimeActivity[];
  canMaintain: boolean;
}

export interface RegimeSaveRequest {
  treatmentRegimeId: number | null;
  revisionCount: number | null;
  orgUnitNo: number | null;
  treatmentRegimeName: string;
  bec: BecFields;
}

export interface ActivitySaveRequest {
  treatmentRegimeActivityId: number | null;
  revisionCount: number | null;
  activityStartOffsetYears: string;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvObjectiveCode1: string;
  silvObjectiveCode2: string;
  silvObjectiveCode3: string;
}

const BASE = '/v1/results/treatment-regimes';
const enc = (v: string | number) => encodeURIComponent(String(v));

async function call<T>(path: string, fallback: string, body?: unknown): Promise<T> {
  const res = await apiFetch(
    path,
    body === undefined
      ? {}
      : {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(body),
        },
  );
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

export const listRegimes = (orgUnitNo: number | null) =>
  call<RegimeList>(
    orgUnitNo === null ? BASE : `${BASE}?orgUnitNo=${enc(orgUnitNo)}`,
    'The treatment regimes could not be loaded.',
  );

export const saveRegime = (req: RegimeSaveRequest) =>
  call<RegimeList>(BASE, 'The treatment regime could not be saved.', req);

export const deleteRegime = (regimeId: number, revisionCount: number) =>
  call<RegimeList>(
    `${BASE}/${enc(regimeId)}/delete`,
    'The treatment regime could not be deleted.',
    {
      revisionCount,
    },
  );

export const deleteRegimeFromDetails = (regimeId: number, revisionCount: number) =>
  call<RegimeList>(
    `${BASE}/${enc(regimeId)}/details-delete`,
    'The treatment regime could not be deleted.',
    { revisionCount },
  );

export function getRegimeDetails(regimeId: number, openingId: number | null) {
  const q = openingId === null ? '' : `?openingId=${enc(openingId)}`;
  return call<RegimeDetails>(
    `${BASE}/${enc(regimeId)}${q}`,
    'The treatment regime could not be loaded.',
  );
}

export const recalculatePlanDates = (
  regimeId: number,
  openingId: number | null,
  overrideActivationDate: string,
  lastRecalculatedDate: string,
) =>
  call<RegimeDetails>(`${BASE}/${enc(regimeId)}/recalculate`, 'Cannot re-calculate plan dates.', {
    openingId,
    overrideActivationDate,
    lastRecalculatedDate,
  });

export const saveRegimeActivity = (regimeId: number, req: ActivitySaveRequest) =>
  call<RegimeDetails>(
    `${BASE}/${enc(regimeId)}/activities`,
    'The activity could not be saved.',
    req,
  );

export const deleteRegimeActivity = (regimeId: number, activityId: number, revisionCount: number) =>
  call<RegimeDetails>(
    `${BASE}/${enc(regimeId)}/activities/${enc(activityId)}/delete`,
    'The activity could not be deleted.',
    { revisionCount },
  );

export const copyRegime = (
  openingId: number,
  treatmentRegimeId: number,
  overrideActivationDate: string,
  lastRecalculatedDate: string,
) =>
  call<{ openingId: number; activityTreatmentUnitIds: number[] }>(
    `/v1/results/openings/${enc(openingId)}/treatment-regime-copy`,
    'The regime could not be copied.',
    { treatmentRegimeId, overrideActivationDate, lastRecalculatedDate },
  );
