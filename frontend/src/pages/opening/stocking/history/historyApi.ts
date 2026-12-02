import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** One RESULTS313 row (backend StdsHistory313Row); '' for NULL. */
export interface StdsHistory313Row {
  stockingEventHistoryId: number;
  amendmentNumber: string;
  amendEventTimestamp: string;
  actionDescription: string;
  suCount: string;
  totalNar: string;
  esfSubmissionId: string;
  submittedBy: string;
  approvedBy: string;
  approveDate: string;
}

/** RESULTS_STCKNG_EVENT_HIST_OBJ (backend StdsHistory314Detail.Event). */
export interface StdsHistoryEvent {
  stockingEventHistoryId: string;
  actionCode: string;
  amendmentNumber: string;
  suCount: string;
  totalNar: string;
  submittedByUserId: string;
  esfSubmissionId: string;
  amendmentEventTimestamp: string;
  approvedByUserId: string;
  approvedDate: string;
  actionDescription: string;
}

export interface StdsHistorySpecies {
  speciesCode: string;
  speciesDesc: string;
  minHeight: string;
  preferredInd: string;
}

export interface StdsHistoryLayer {
  layerId: string;
  layerCode: string;
  targetStocking: string;
  minHorizontal: string;
  minPreferred: string;
  minPostSpacing: string;
  maxPostSpacing: string;
  maxConiferous: string;
  relativeHeight: string;
  treeSizeUnitCode: string;
  residualBasalArea: string;
  minStockingStandard: string;
  species: StdsHistorySpecies[];
}

/** RESULTS_STCKNG_HIS_DETAILS_OBJ (backend StdsHistory314Detail.Unit). */
export interface StdsHistoryUnit {
  stockingEventHistoryId: string;
  stockingStandardUnitId: string;
  suId: string;
  standardsRegimeId: string;
  netArea: string;
  maxSoilDisturbance: string;
  varianceInd: string;
  regenDelayOffsetYears: string;
  regenObligationInd: string;
  noRegenEarlyOffsetYears: string;
  noRegenLateOffsetYears: string;
  freeGrowingEarlyOffsetYears: string;
  freeGrowingLateOffsetYears: string;
  amendmentRationaleComment: string;
  standardsRegimeName: string;
  expiryDate: string;
  standardsObjective: string;
  geographicDescription: string;
  bgcZoneCode: string;
  bgcSubzoneCode: string;
  bgcVariant: string;
  bgcPhase: string;
  becSiteSeriesCd: string;
  becSiteSeriesPhaseCd: string;
  becSeral: string;
  singleLayerInd: string;
  layers: StdsHistoryLayer[];
}

/** RESULTS314 (backend StdsHistory314Detail); a missing side is null. */
export interface StdsHistory314Detail {
  suIds: string[];
  base: StdsHistoryEvent | null;
  compare: StdsHistoryEvent | null;
  baseUnit: StdsHistoryUnit | null;
  compareUnit: StdsHistoryUnit | null;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/stocking-history`;

/** RESULTS313 GET. */
export async function getStdsHistory(openingId: number): Promise<StdsHistory313Row[]> {
  const res = await apiFetch(base(openingId));
  if (!res.ok)
    throw await toRuleFailure(res, 'The stocking standards history could not be loaded.');
  return (await res.json()) as StdsHistory313Row[];
}

/** RESULTS314 GET for an event and (on paging) an SU. */
export async function getStdsHistoryDetail(
  openingId: number,
  eventId: string,
  stockingStandardUnitId: string | null,
): Promise<StdsHistory314Detail> {
  const q = stockingStandardUnitId
    ? `?stockingStandardUnitId=${encodeURIComponent(stockingStandardUnitId)}`
    : '';
  const res = await apiFetch(`${base(openingId)}/${encodeURIComponent(eventId)}${q}`);
  if (!res.ok) throw await toRuleFailure(res, 'The history details could not be loaded.');
  return (await res.json()) as StdsHistory314Detail;
}
