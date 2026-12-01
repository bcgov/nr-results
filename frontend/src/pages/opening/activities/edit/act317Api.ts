import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** Backend opening.activity.maintain.Act317Views.StockRow (RESULTS_PLANTING_STOCK_OBJ). */
export interface Act317StockRow {
  plantRsltSeqNo: number;
  silvTreeSpeciesCode: string;
  silvTreeSpeciesDesc: string;
  numberPlanted: string;
  plantedNoBeyondXferLimit: string;
  climateBasedSeedXferInd: string;
  bidPricePerTree: string;
  /** The seedlot, else the vegetative lot (legacy single Lot field). */
  seedlotNumber: string;
  sparRequestId: string;
  seedlingStockTypeCode: string;
  seedlingContainerCode: string;
  seedlingStockAgeCode: string;
}

/** Backend Act317Views.Activity (legacy ActivityBean after RESULTS_317_MNT_ACT_RSLTS.GET). */
export interface Act317Activity {
  activityTreatmentUnitId: number;
  licenseeId: string;
  projectId: string;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvObjectiveCode1: string;
  silvObjectiveCode2: string;
  silvObjectiveCode3: string;
  silvFundSourceCode: string;
  completionDate: string;
  plannedDate: string;
  resultsInd: string;
  actualTreatmentCost: string;
  plannedTreatmentCost: string;
  treatmentAmount: string;
  plannedTreatmentAmount: string;
  silvActivityMeasurementCode: string;
  fiaProjectId: string;
  actPlantedNum: string;
  commentsInd: string;
  spatialInd: string;
  targetPreparedSpots: string;
  pruningMinCrownPct: string;
  stemsToPrune: string;
  totalStemsPerHa: string;
  pruneHeight: string;
  minAcceptableDensity: string;
  interTreeMinDistance: string;
  interTreeTargetDistance: string;
  interTreeVariation: string;
  maxTreesPerPlot: string;
  maxTreesPerHa: string;
  surveyNumPlots: string;
  surveyMinPlotsPerStratum: string;
  revisionCount: number | null;
  plantingStock: Act317StockRow[];
}

export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

/** Backend Act317Views.Screen. */
export interface Act317Screen {
  openingId: number;
  /** null for a new activity. */
  activity: Act317Activity | null;
  /** Results317ButtonManager.getUserPermission. */
  userPermission: boolean;
  /** Results317FieldManager.getProjectIdEnabled. */
  projectIdEnabled: boolean;
  /** getEnableDelete: a saved activity that has planting stock rows. */
  stockBlocksDelete: boolean;
  messages: UiMessage[];
}

/** One planting stock grid row as posted (backend Act317Requests.StockRow). */
export interface Act317StockInput {
  silvTreeSpeciesCode: string;
  numberPlanted: string;
  plantedNoBeyondXferLimit: string;
  climateBasedSeedXferInd: string;
  sparRequestId: string;
  seedlotNumber: string;
  bidPricePerTree: string;
}

/** The editable activity fields (backend Act317Requests.Save without keyCheck / revision / rows). */
export interface Act317Fields {
  newActivityType: string;
  licenseeId: string;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvObjectiveCode1: string;
  silvObjectiveCode2: string;
  silvObjectiveCode3: string;
  silvFundSourceCode: string;
  plannedDate: string;
  plannedTreatmentAmount: string;
  plannedTreatmentCost: string;
  completionDate: string;
  treatmentAmount: string;
  actualTreatmentCost: string;
  fiaProjectId: string;
  projectId: string;
  targetPreparedSpots: string;
  totalStemsPerHa: string;
  stemsToPrune: string;
  pruneHeight: string;
  pruningMinCrownPct: string;
  minAcceptableDensity: string;
  interTreeTargetDistance: string;
  interTreeMinDistance: string;
  interTreeVariation: string;
  maxTreesPerPlot: string;
  maxTreesPerHa: string;
  surveyNumPlots: string;
  surveyMinPlotsPerStratum: string;
}

export interface Act317SaveRequest extends Act317Fields {
  keyCheck: TombstoneKeyCheck | null;
  revisionCount: number | null;
  plantingStock: Act317StockInput[];
}

export interface Act317Deleted {
  openingId: number;
  activityTreatmentUnitId: number;
  messages: UiMessage[];
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/activity-details`;

const json = (body: unknown): RequestInit => ({
  body: JSON.stringify(body),
  headers: { 'Content-Type': 'application/json' },
});

async function read<T>(res: Response, fallback: string): Promise<T> {
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

/** A blank activity (315 Add Activity). */
export async function getNewActivity(openingId: number): Promise<Act317Screen> {
  return read(await apiFetch(`${base(openingId)}/new`), 'The activity could not be loaded.');
}

/** RESULTS_317_MNT_ACT_RSLTS.GET. */
export async function getActivity(openingId: number, atuId: number): Promise<Act317Screen> {
  return read(await apiFetch(`${base(openingId)}/${atuId}`), 'The activity could not be loaded.');
}

/** Save: add when `atuId` is null, else change. */
export async function saveActivity(
  openingId: number,
  atuId: number | null,
  req: Act317SaveRequest,
): Promise<Act317Screen> {
  const res =
    atuId == null
      ? await apiFetch(base(openingId), { method: 'POST', ...json(req) })
      : await apiFetch(`${base(openingId)}/${atuId}`, { method: 'PUT', ...json(req) });
  return read(res, 'The activity could not be saved.');
}

/** Delete (RESULTS_317_MNT_ACT_RSLTS.REMOVE). */
export async function deleteActivity(
  openingId: number,
  atuId: number,
  req: { keyCheck: TombstoneKeyCheck | null; revisionCount: number | null },
): Promise<Act317Deleted> {
  return read(
    await apiFetch(`${base(openingId)}/${atuId}`, { method: 'DELETE', ...json(req) }),
    'The activity could not be deleted.',
  );
}
