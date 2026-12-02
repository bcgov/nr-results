import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { BecFields } from '@/services/bgcSearch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/**
 * RESULTS312 Stocking Standard Amendment Request API (backend
 * opening.stocking.amend, controller StockingAmendmentController). Text values
 * are as the legacy beans held them ('' for NULL), so they compare with the
 * approved values exactly as legacy compareText did.
 */

/** One amended SU (STOCKING_STANDARD_UNIT_AMD + STOCKING_ECOLOGY_AMD). */
export interface AmdSu {
  stockingStandardUnitId: number;
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  standardsRegimeId: string;
  standardsRegimeName: string;
  expiryDate: string;
  standardsObjective: string;
  geographicDescription: string;
  additionalStandards: string;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  amendmentRationaleComment: string;
  varianceInd: string;
  commentYn: string;
  /** RESULTS_MILESTONES_DECLARED: 'Y' when a milestone of the live SU is declared. */
  stdsRegimeIdDisplayOnly: string;
  regenDate: string;
  bec: BecFields;
  stockingEcologyId: number | null;
  revisionCountSsua: number | null;
  revisionCountSe: number | null;
  revisionCountSsu: number | null;
  /** Amended layer ids by code: '1'..'4', and 'I' only for a single-layer SU. */
  layerIds: Record<string, number>;
}

export interface AmdLayer {
  stockingLayerId: number;
  stockingLayerCode: string;
  targetStocking: string;
  minHorizontalDistance: string;
  minPrefStockingStandard: string;
  minStockingStandard: string;
  residualBasalArea: string;
  minPostSpacing: string;
  maxPostSpacing: string;
  maxConifer: string;
  hghtRelativeToComp: string;
  treeSizeUnitCode: string;
  revisionCount: number;
}

export type LayerValues = Omit<AmdLayer, 'stockingLayerId' | 'stockingLayerCode' | 'revisionCount'>;

export interface AmdSpecies {
  silvTreeSpeciesCode: string;
  speciesDescription: string;
  minHeight: string;
  revisionCount: number;
}

export interface ApprovedSpecies {
  silvTreeSpeciesCode: string;
  minHeight: string;
}

/** The live (approved) values: blanks when the SU only exists in the amendment. */
export interface Approved {
  found: boolean;
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  standardsRegimeId: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  bec: BecFields;
  layer: LayerValues;
  preferred: ApprovedSpecies[];
  acceptable: ApprovedSpecies[];
}

export interface Declared {
  regenDeclaredDate: string;
  freeGrowDeclaredDate: string;
  noRegenDeclaredDate: string;
}

export interface FspLink {
  fspId: string;
  amendmentNumber: string;
}

export interface AmendmentScreen {
  openingId: number;
  openingStatusCode: string;
  openingRevisionCount: number;
  amendmentNumber: number | null;
  approveDate: string;
  openCategoryCode: string;
  spatialRequiredInd: string;
  submittedByUserid: string;
  submittedDate: string;
  sus: AmdSu[];
  /** Index of the shown SU, -1 when there is none. */
  suIndex: number;
  declared: Declared;
  layerCode: string;
  layer: AmdLayer | null;
  preferred: AmdSpecies[];
  acceptable: AmdSpecies[];
  approved: Approved | null;
  fspLinks: FspLink[];
}

export interface RegimeDefaults {
  standardsRegimeId: string;
  standardsRegimeName: string;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  additionalStandards: string;
}

export interface WriteResult {
  stockingStandardUnitId: number | null;
  /** Legacy confChangedRegimeSave: show "Standards Regime ID has changed and has been overwritten." */
  regimeChanged: boolean;
  /** The save copied the Exhibit A spatial (legacy then showed exhibit.waiting; not with live maps). */
  exhibitARequested?: boolean;
}

type KC = { keyCheck: TombstoneKeyCheck | null };

export interface SuSaveRequest extends KC {
  stockingStandardUnitId: number | null;
  revisionCountSsua: number | null;
  stockingEcologyId: number | null;
  revisionCountSe: number | null;
  openingRevisionCount: number;
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  standardsRegimeId: string;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  bec: BecFields;
  /** "Include Exhibit A Spatial" (woodlot categories): 'Y' copies the Exhibit A polygon to the SU geometry. */
  includeExhibitAInd: string;
}

export interface RationaleSaveRequest extends KC {
  stockingStandardUnitId: number | null;
  revisionCountSsua: number | null;
  openingRevisionCount: number;
  amendmentRationaleComment: string;
}

export interface SuDeleteRequest extends KC {
  stockingStandardUnitId: number;
  revisionCountSsua: number | null;
  revisionCountSe: number | null;
  openingRevisionCount: number;
}

export interface LayerSaveRequest extends KC, LayerValues {
  stockingStandardUnitId: number;
  stockingLayerCode: string;
  stockingLayerId: number | null;
  revisionCount: number | null;
  openingRevisionCount: number;
}

export interface LayerRequest extends KC {
  stockingStandardUnitId: number;
  stockingLayerCode: string;
  stockingLayerId: number | null;
  revisionCount: number | null;
  openingRevisionCount: number;
}

export interface SpeciesSaveRequest extends KC {
  stockingStandardUnitId: number;
  stockingLayerCode: string;
  stockingLayerId: number | null;
  silvTreeSpeciesCodeNew: string;
  silvTreeSpeciesCodeOld: string;
  minHeight: string;
  revisionCount: number | null;
  openingRevisionCount: number;
}

export interface SpeciesDeleteRequest extends KC {
  stockingStandardUnitId: number;
  stockingLayerId: number | null;
  silvTreeSpeciesCode: string;
  revisionCount: number;
  openingRevisionCount: number;
}

export interface CopyLayersRequest extends KC {
  stockingStandardUnitId: number;
  stockingLayerId: number | null;
  copyToLayers: string[];
}

export interface DiscardRequest extends KC {
  openingRevisionCount: number;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/stocking-amendment`;

export async function getAmendment(
  openingId: number,
  suId?: number | null,
  layer?: string | null,
): Promise<AmendmentScreen> {
  const q = new URLSearchParams();
  if (suId != null) q.set('suId', String(suId));
  if (layer) q.set('layer', layer);
  const qs = q.toString();
  const res = await apiFetch(`${base(openingId)}${qs ? `?${qs}` : ''}`);
  if (!res.ok) throw await toRuleFailure(res, 'The amendment could not be loaded.');
  return (await res.json()) as AmendmentScreen;
}

export async function getRegimeDefaults(
  openingId: number,
  regimeId: string,
): Promise<RegimeDefaults> {
  const res = await apiFetch(`${base(openingId)}/regime-defaults/${encodeURIComponent(regimeId)}`);
  if (!res.ok) throw await toRuleFailure(res, 'The standards regime could not be read.');
  return (await res.json()) as RegimeDefaults;
}

async function post(openingId: number, path: string, body: unknown, failure: string) {
  const res = await apiFetch(`${base(openingId)}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await toRuleFailure(res, failure);
  return (await res.json()) as WriteResult;
}

export const saveSu = (openingId: number, r: SuSaveRequest) =>
  post(openingId, '/su', r, 'The standards unit could not be saved.');
export const deleteSu = (openingId: number, r: SuDeleteRequest) =>
  post(openingId, '/su/delete', r, 'The standards unit could not be deleted.');
export const saveRationale = (openingId: number, r: RationaleSaveRequest) =>
  post(openingId, '/rationale', r, 'The rationale could not be saved.');
export const saveLayer = (openingId: number, r: LayerSaveRequest) =>
  post(openingId, '/layer', r, 'The layer could not be saved.');
export const deleteLayer = (openingId: number, r: LayerRequest) =>
  post(openingId, '/layer/delete', r, 'The layer could not be deleted.');
export const convertLayers = (openingId: number, toMulti: boolean, r: LayerRequest) =>
  post(
    openingId,
    toMulti ? '/layer/convert-to-multi' : '/layer/convert-to-single',
    r,
    'The layers could not be converted.',
  );
export const copyLayers = (openingId: number, r: CopyLayersRequest) =>
  post(openingId, '/layer/copy', r, 'The layer could not be copied.');
export const saveSpecies = (openingId: number, preferred: boolean, r: SpeciesSaveRequest) =>
  post(
    openingId,
    preferred ? '/species/preferred' : '/species/acceptable',
    r,
    'The species could not be saved.',
  );
export const deleteSpecies = (openingId: number, preferred: boolean, r: SpeciesDeleteRequest) =>
  post(
    openingId,
    preferred ? '/species/preferred/delete' : '/species/acceptable/delete',
    r,
    'The species could not be deleted.',
  );
export const discardAmendment = (openingId: number, r: DiscardRequest) =>
  post(openingId, '/discard', r, 'The amendment could not be deleted.');
