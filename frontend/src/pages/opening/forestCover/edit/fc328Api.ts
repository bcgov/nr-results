import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** One species row (backend Fc328Form.Species); typed text, '' for empty. */
export interface Fc328Species {
  order: string;
  speciesCode: string;
  speciesPercent: string;
  age: string;
  height: string;
}

/** One damage agent row (backend Fc328Form.Damage). */
export interface Fc328Damage {
  damageAgentCode: string;
  damagePercent: string;
  area: string;
}

/**
 * One stratum of the layer matrix (backend Fc328Form.Stratum, legacy ForestCoverLayer).
 * `added` is legacy isNew; `layerId` is set for a stored layer (which makes it non-empty).
 */
export interface Fc328Stratum {
  layerCode: string;
  added: boolean;
  deleted: boolean;
  layerId: string;
  crownClosure: string;
  basalArea: string;
  totalStems: string;
  totalWellSpaced: string;
  wellSpaced: string;
  freeGrowingStems: string;
  species: Fc328Species[];
  damageAgents: Fc328Damage[];
}

/** One row of the 5 x 3 matrix (legacy Layer): inventory, silviculture, veteran. */
export interface Fc328LayerRow {
  added: boolean;
  strata: Fc328Stratum[];
}

/** One non-mapped area (legacy NonMappedArea). */
export interface Fc328Nma {
  nonMappedAreaId: string;
  nonMappedArea: string;
  stockingStatusCode: string;
  stockingTypeCode: string;
}

/** One polygon (backend Fc328Form.Polygon, legacy ForestCoverPolygon). */
export interface Fc328Polygon {
  forestCoverId: string;
  added: boolean;
  lastActionDate: string;
  hasComment: boolean;
  stockingStandardUnitId: string;
  standardsUnitId: string;
  polygonNo: string;
  polygonArea: string;
  polygonNetArea: string;
  referenceYear: string;
  reserveTypeCode: string;
  reserveObjectiveCode: string;
  siteClassCode: string;
  siteIndex: string;
  siteIndexSourceCode: string;
  stockingStatusCode: string;
  stockingTypeCode: string;
  treeSpeciesCode: string;
  treeCoverPatternCode: string;
  reEntryYear: string;
  includeExhibitA: boolean;
  nonMappedAreas: Fc328Nma[];
  layers: Fc328LayerRow[];
}

export interface Fc328SuOption {
  stockingStandardUnitId: string;
  standardsUnitId: string;
}

/** The edit screen (backend Fc328Views.Screen). */
export interface Fc328Screen {
  openingId: number;
  newForestCover: boolean;
  openingStatusCode: string;
  openCategoryCode: string;
  exhibitAApplies: boolean;
  locked: boolean;
  suOptions: Fc328SuOption[];
  polygons: Fc328Polygon[];
  polygonIndex: number;
}

export interface Fc328SaveRequest {
  keyCheck: TombstoneKeyCheck | null;
  newForestCover: boolean;
  polygons: Fc328Polygon[];
  polygonIndex: number;
}

export interface Fc328SaveResult {
  screen: Fc328Screen;
  messages: { kind: 'INFO' | 'ERROR'; text: string }[];
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/forest-cover/edit`;

/** Edit from RESULTS321 (positioned on forestCoverId), or New Forest Cover from RESULTS320. */
export async function getForestCoverEdit(
  openingId: number,
  forestCoverId: string | null,
  isNew: boolean,
): Promise<Fc328Screen> {
  const url = isNew
    ? `${base(openingId)}/new`
    : `${base(openingId)}${forestCoverId ? `?forestCoverId=${encodeURIComponent(forestCoverId)}` : ''}`;
  const res = await apiFetch(url);
  if (!res.ok) throw await toRuleFailure(res, 'The forest cover could not be loaded.');
  return (await res.json()) as Fc328Screen;
}

export async function saveForestCover(
  openingId: number,
  req: Fc328SaveRequest,
): Promise<Fc328SaveResult> {
  const res = await apiFetch(base(openingId), {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The forest cover could not be saved.');
  return (await res.json()) as Fc328SaveResult;
}
