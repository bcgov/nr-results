import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** One RESULTS320 grid row (backend Fc320Row). Texts, '' for NULL. */
export interface Fc320Row {
  forestCoverId: number;
  forestCoverLayerId: string;
  standardsUnitId: string;
  silvPolygonNo: string;
  nonMappedAreaId: string;
  layerNo: string;
  silvPolygonArea: string;
  silvPolygonNetArea: string;
  stockingStatus: string;
  stockingType: string;
  referenceYear: string;
  treeSpecies1: string;
  treeSpecies2: string;
  treeSpecies3: string;
  totalStemsPerHa: string;
  totalWellSpacedStemsPerHa: string;
  wellSpacedStemsPerHa: string;
  freeGrowingStemsPerHa: string;
}

/** RESULTS320 screen data with the server-computed link enablement (backend Fc320Summary). */
export interface Fc320Summary {
  lastActionDate: string;
  /** 'Yes' / 'No' */
  commentInd: string;
  openingCategory: string;
  disturbanceExists: boolean;
  deleteEnabled: boolean;
  newEnabled: boolean;
  historyEnabled: boolean;
  rows: Fc320Row[];
}

/** One RESULTS321 polygon (backend Fc321Detail.Polygon). */
export interface Fc321Polygon {
  commentInd: string;
  lastActionDate: string;
  stockingStandardUnitId: string;
  forestCoverId: number;
  silvPolygonNo: string;
  silvPolygonArea: string;
  silvPolygonNetArea: string;
  referenceYear: string;
  reentryYear: string;
  siteIndex: string;
  stockingStatus: string;
  stockingType: string;
  silvReserve: string;
  silvReserveObjective: string;
  treeCoverPattern: string;
  siteClass: string;
  treeSpecies: string;
  siteIndexSource: string;
  stockingStatusCode: string;
  stockingTypeCode: string;
  silvReserveCode: string;
  silvReserveObjectiveCode: string;
  treeCoverPatternCode: string;
  siteClassCode: string;
  treeSpeciesCode: string;
  siteIndexSourceCode: string;
  standardsUnitId: string;
}

export interface Fc321NonMappedArea {
  nonMappedAreaId: string;
  nonMappedArea: string;
  stockingStatusCode: string;
  stockingTypeCode: string;
}

export interface Fc321Species {
  forestLayer: string;
  speciesOrder: string;
  treeSpecies: string;
  treeSpeciesPct: string;
  avgAge: string;
  avgHeight: string;
}

export interface Fc321DamageAgent {
  forestLayer: string;
  silvDamageAgent: string;
  incidencePct: string;
  incidenceArea: string;
}

export interface Fc321LayerValues {
  forestCoverLayerId: string;
  layerDescription: string;
  forestLayer: string;
  basalArea: string;
  crownClosurePct: string;
  totalStemsPerHa: string;
  wellSpacedStemsPerHa: string;
  totalWellSpacedStemsPerHa: string;
  freeGrowingStemsPerHa: string;
}

/** One of the 11 legacy layer sections (I, 1, 1S, ... S, V) with its show flag. */
export interface Fc321Layer {
  code: string;
  description: string;
  show: boolean;
  values: Fc321LayerValues[];
  species: Fc321Species[];
  damageAgents: Fc321DamageAgent[];
}

/** RESULTS321 data (backend Fc321Detail). */
export interface Fc321Detail {
  /** YYYY-MM-DD of the archived forest cover, '' for the current one. */
  landStatusDate: string;
  historical: boolean;
  polygons: Fc321Polygon[];
  /** The polygon shown, -1 when there are none. */
  index: number;
  resultSetChanged: boolean;
  editEnabled: boolean;
  nonMappedAreas: Fc321NonMappedArea[];
  layers: Fc321Layer[];
}

/** One RESULTS329 row (backend Fc329Row). */
export interface Fc329Row {
  fcDate: string;
  /** YYYY-MM-DD of the snapshot. */
  landStatusDate: string;
  np: string;
  nsr: string;
  imm: string;
  other: string;
  total: string;
  openingMapImageId: string;
  /** 'Y' / 'N' */
  map: string;
  /** 'H', 'C' or '' (no details). */
  history: string;
}

/** What positions the 321 pager (legacy setListItemIndex / VCR offset + listSize). */
export interface Fc321Query {
  landStatusDate?: string | null;
  forestCoverId?: number | null;
  index?: number | null;
  expectedCount?: number | null;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/forest-cover`;

export async function getForestCoverSummary(openingId: number): Promise<Fc320Summary> {
  const res = await apiFetch(base(openingId));
  if (!res.ok) throw await toRuleFailure(res, 'The forest cover could not be loaded.');
  return (await res.json()) as Fc320Summary;
}

export async function getForestCoverDetail(
  openingId: number,
  q: Fc321Query = {},
): Promise<Fc321Detail> {
  const p = new URLSearchParams();
  if (q.landStatusDate) p.set('landStatusDate', q.landStatusDate);
  if (q.forestCoverId != null) p.set('forestCoverId', String(q.forestCoverId));
  if (q.index != null) p.set('index', String(q.index));
  if (q.expectedCount != null) p.set('expectedCount', String(q.expectedCount));
  const qs = p.toString();
  const res = await apiFetch(`${base(openingId)}/detail${qs ? `?${qs}` : ''}`);
  if (!res.ok) throw await toRuleFailure(res, 'The forest cover could not be loaded.');
  return (await res.json()) as Fc321Detail;
}

export async function getForestCoverHistory(openingId: number): Promise<Fc329Row[]> {
  const res = await apiFetch(`${base(openingId)}/history`);
  if (!res.ok) throw await toRuleFailure(res, 'The forest cover history could not be loaded.');
  return (await res.json()) as Fc329Row[];
}

/** Delete Forest Cover (System Admin): removes all forest cover of the opening; 204 on success. */
export async function deleteForestCover(
  openingId: number,
  req: { keyCheck: TombstoneKeyCheck | null; revisionCount: number | null },
): Promise<void> {
  const res = await apiFetch(base(openingId), {
    method: 'DELETE',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The forest cover could not be deleted.');
}
