import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { BecFields } from '@/services/bgcSearch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** Backend opening.stocking.edit.Su311Views (legacy RESULTS_311_APP_VAR / _SUB_LAYERS / _SUB_SPECIES GET). */
export interface Su311Species {
  silvTreeSpeciesCode: string;
  /** `CODE - DESCRIPTION`. */
  speciesDescription: string;
  minHeight: string;
  revisionCount: number;
}

export interface Su311Layer {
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
  preferred: Su311Species[];
  acceptable: Su311Species[];
}

export interface Su311FspLink {
  fspId: string;
  amendmentNumber: string;
}

export interface Su311Unit {
  stockingStandardUnitId: number;
  standardsUnitId: string;
  netArea: string;
  expiryDate: string;
  maxAllowSoilDistPct: string;
  commentYn: string;
  fspLinks: Su311FspLink[];
  standardsRegimeId: string;
  standardsRegimeName: string;
  varianceInd: string;
  standardsObjective: string;
  geographicDescription: string;
  additionalStandards: string;
  bec: BecFields;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  regenDeclaredDate: string;
  freeGrowDeclaredDate: string;
  noRegenDeclaredDate: string;
  revisionCountSsu: number;
  stockingEcologyId: number | null;
  revisionCountSe: number | null;
  stdsRegimeIdDisplayOnly: string;
  regenDate: string;
  layers: Su311Layer[];
}

export interface Su311UnitRow {
  stockingStandardUnitId: number;
  standardsUnitId: string;
  standardsRegimeId: string;
}

export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

export interface Su311Screen {
  openingId: number;
  /** Effective audit code (COR / VAR / MIN / SPA) after the MIN to SPA upgrade. */
  mode: string;
  modeSlug: string;
  pageTitle: string;
  openingStatusCode: string;
  openingRevisionCount: number | null;
  approveDate: string;
  spatialRequired: boolean;
  openCategoryCode: string;
  orgUnitName: string;
  clientName: string;
  units: Su311UnitRow[];
  selected: Su311Unit | null;
  amendmentNumber: number | null;
  savedCommentId: number | null;
  messages: UiMessage[];
}

export interface Su311Regime {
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

/** What every write carries. */
interface Base {
  keyCheck: TombstoneKeyCheck | null;
  mode: string;
}

export interface SaveSuRequest extends Base {
  amendmentNumber: number | null;
  openingRevisionCount: number | null;
  revisionCountSsu: number | null;
  stockingEcologyId: number | null;
  revisionCountSe: number | null;
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  newStandardsRegimeId: string;
  bec: BecFields;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  /** "Include Exhibit A Spatial" (woodlot categories): 'Y' copies the Exhibit A polygon to the SU geometry. */
  includeExhibitAInd: string;
}

export interface DeleteSuRequest extends Base {
  amendmentNumber: number | null;
  openingRevisionCount: number | null;
  revisionCountSsu: number | null;
  revisionCountSe: number | null;
}

export interface LayerValues {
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
}

export interface SaveLayerRequest extends Base, LayerValues {
  amendmentNumber: number | null;
  openingRevisionCount: number | null;
  stockingLayerId: number | null;
  revisionCount: number | null;
}

export interface DeleteLayerRequest extends Base {
  openingRevisionCount: number | null;
  stockingLayerId: number | null;
  revisionCount: number | null;
}

export interface ConvertLayersRequest extends Base {
  openingRevisionCount: number | null;
  stockingLayerId: number | null;
  direction: 'MULTI' | 'SINGLE';
}

export interface CopyLayersRequest extends Base {
  stockingLayerId: number | null;
  copyToLayers: string[];
}

export interface SaveSpeciesRequest extends Base {
  amendmentNumber: number | null;
  openingRevisionCount: number | null;
  stockingLayerId: number | null;
  silvTreeSpeciesCodeNew: string;
  silvTreeSpeciesCodeOld: string;
  minHeight: string;
  revisionCount: number | null;
}

export interface DeleteSpeciesRequest extends Base {
  openingRevisionCount: number | null;
  stockingLayerId: number | null;
  silvTreeSpeciesCode: string;
  revisionCount: number | null;
}

export interface SaveCommentRequest extends Base {
  amendmentNumber: number | null;
  revisionCountSsu: number | null;
  silvicultureCommentId: number | null;
  commentText: string;
}

const enc = (v: string | number) => encodeURIComponent(String(v));
const base = (openingId: number) => `/v1/results/openings/${enc(openingId)}/stocking-standards`;

async function send<T>(url: string, method: string, body: unknown, fallback: string): Promise<T> {
  const res = await apiFetch(url, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

export async function getSu311(
  openingId: number,
  suId: number | null,
  mode: string,
): Promise<Su311Screen> {
  const path = suId == null ? '/edit' : `/${enc(suId)}/edit`;
  const res = await apiFetch(`${base(openingId)}${path}?mode=${enc(mode)}`);
  if (!res.ok) throw await toRuleFailure(res, 'The stocking standard could not be loaded.');
  return (await res.json()) as Su311Screen;
}

export async function getRegime(openingId: number, regimeId: string): Promise<Su311Regime> {
  const res = await apiFetch(`${base(openingId)}/edit/regimes/${enc(regimeId)}`);
  if (!res.ok) throw await toRuleFailure(res, 'The standards regime could not be loaded.');
  return (await res.json()) as Su311Regime;
}

export const addSu = (openingId: number, req: SaveSuRequest) =>
  send<Su311Screen>(`${base(openingId)}/edit/su`, 'POST', req, 'The SU could not be saved.');

export const saveSu = (openingId: number, suId: number, req: SaveSuRequest) =>
  send<Su311Screen>(`${base(openingId)}/${enc(suId)}/su`, 'PUT', req, 'The SU could not be saved.');

export const deleteSu = (openingId: number, suId: number, req: DeleteSuRequest) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/su/delete`,
    'POST',
    req,
    'The SU could not be deleted.',
  );

export const saveLayer = (openingId: number, suId: number, code: string, req: SaveLayerRequest) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/layers/${enc(code)}`,
    'PUT',
    req,
    'The layer could not be saved.',
  );

export const deleteLayer = (
  openingId: number,
  suId: number,
  code: string,
  req: DeleteLayerRequest,
) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/layers/${enc(code)}/delete`,
    'POST',
    req,
    'The layer could not be deleted.',
  );

export const convertLayers = (openingId: number, suId: number, req: ConvertLayersRequest) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/layers/convert`,
    'POST',
    req,
    'The layers could not be converted.',
  );

export const copyLayers = (openingId: number, suId: number, req: CopyLayersRequest) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/copy-layers`,
    'POST',
    req,
    'The layers could not be copied.',
  );

export const saveSpecies = (
  openingId: number,
  suId: number,
  code: string,
  list: 'preferred' | 'acceptable',
  req: SaveSpeciesRequest,
) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/layers/${enc(code)}/species/${list}`,
    'PUT',
    req,
    'The species could not be saved.',
  );

export const deleteSpecies = (
  openingId: number,
  suId: number,
  code: string,
  list: 'preferred' | 'acceptable',
  req: DeleteSpeciesRequest,
) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/layers/${enc(code)}/species/${list}/delete`,
    'POST',
    req,
    'The species could not be deleted.',
  );

export const saveComment = (openingId: number, suId: number, req: SaveCommentRequest) =>
  send<Su311Screen>(
    `${base(openingId)}/${enc(suId)}/rationale`,
    'PUT',
    req,
    'The rationale could not be saved.',
  );
