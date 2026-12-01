/**
 * RESULTS328 structural rules, done client-side (legacy: server round trips on the session
 * ForestCover in Results321OpenForestCovEditForm / ForestCoverPolygon / Layer; docs/legacy/screens.md
 * "F328 Forest Cover Edit", business-rules-java.md §9 "Java object model"). Every function is pure.
 */
import type { CodeEntry } from '@/services/codeLists';

import type {
  Fc328Damage,
  Fc328LayerRow,
  Fc328Nma,
  Fc328Polygon,
  Fc328Species,
  Fc328Stratum,
} from './fc328Api';

/** Layer.layerCodes: the positional layer code of each cell. */
export const CODES: readonly (readonly string[])[] = [
  ['I', 'S', 'V'],
  ['1', '1S', 'V'],
  ['2', '2S', 'V'],
  ['3', '3S', 'V'],
  ['4', '4S', 'V'],
];

/** Results321OpenForestCovEditForm.layerLabels, by row * 3 + stratum. */
export const LAYER_LABELS = [
  'I  Inventory Layer',
  'S  Silviculture Layer - even aged',
  'V  Veteran',
  '1  Mature',
  '1S  Silviculture Layer 1 - uneven aged',
  'V  Veteran',
  '2  Pole',
  '2S  Silviculture Layer 2 - uneven aged',
  'V  Veteran',
  '3  Sapling',
  '3S  Silviculture Layer 3 - uneven aged',
  'V  Veteran',
  '4  Regen',
  '4S  Silviculture Layer 4 - uneven aged',
  'V  Veteran',
];

export const INVENTORY = 0;
export const SILVICULTURE = 1;

export const ADD_LAYER = 'Add Layer';
export const TO_SINGLE = 'Convert to Single Layer';
export const TO_MULTI = 'Convert to Multi-layer';
export type ToggleLabel = typeof ADD_LAYER | typeof TO_SINGLE | typeof TO_MULTI;

export const blankStratum = (code: string, added = false): Fc328Stratum => ({
  layerCode: code,
  added,
  deleted: false,
  layerId: '',
  crownClosure: '',
  basalArea: '',
  totalStems: '',
  totalWellSpaced: '',
  wellSpaced: '',
  freeGrowingStems: '',
  species: [],
  damageAgents: [],
});

const blankRow = (row: number, added = false): Fc328LayerRow => ({
  added,
  strata: CODES[row].map((c, s) => blankStratum(c, added && s === INVENTORY)),
});

/** `new ForestCoverPolygon()` + setIsNew(true) (Add Polygon, New). */
export const blankPolygon = (): Fc328Polygon => ({
  forestCoverId: '',
  added: true,
  lastActionDate: '',
  hasComment: false,
  stockingStandardUnitId: '',
  standardsUnitId: '',
  polygonNo: '',
  polygonArea: '',
  polygonNetArea: '',
  referenceYear: '',
  reserveTypeCode: '',
  reserveObjectiveCode: '',
  siteClassCode: '',
  siteIndex: '',
  siteIndexSourceCode: '',
  stockingStatusCode: '',
  stockingTypeCode: '',
  treeSpeciesCode: '',
  treeCoverPatternCode: '',
  reEntryYear: '',
  includeExhibitA: false,
  nonMappedAreas: [],
  layers: CODES.map((_, r) => blankRow(r)),
});

// ── emptiness (ForestCoverLayer / Layer isEmpty, isEmptyIgnoreNew) ──

export const stratumEmptyIgnoreNew = (s: Fc328Stratum) =>
  s.species.length === 0 &&
  s.damageAgents.length === 0 &&
  !s.crownClosure &&
  !s.basalArea &&
  !s.totalStems &&
  !s.totalWellSpaced &&
  !s.wellSpaced &&
  !s.freeGrowingStems &&
  !s.layerId;

export const stratumEmpty = (s: Fc328Stratum) => !s.added && stratumEmptyIgnoreNew(s);

export const rowEmptyIgnoreNew = (r: Fc328LayerRow) => r.strata.every(stratumEmpty);

export const rowEmpty = (r: Fc328LayerRow) => !r.added && rowEmptyIgnoreNew(r);

// ── the layer toggle (getMultiLayerToggleLabel, golayer / gomulti / gosingle) ──

export function toggleLabel(p: Fc328Polygon): ToggleLabel {
  if (p.layers.every(rowEmptyIgnoreNew)) return ADD_LAYER;
  if (rowEmpty(p.layers[0])) return TO_SINGLE;
  return TO_MULTI;
}

const withCodes = (row: Fc328LayerRow, r: number): Fc328LayerRow => ({
  ...row,
  strata: row.strata.map((s, i) => ({ ...s, layerCode: CODES[r][i] })),
});

const setRows = (p: Fc328Polygon, layers: Fc328LayerRow[]): Fc328Polygon => ({ ...p, layers });

/**
 * The toggle button. "Add Layer" (golayer): row 0's inventory layer added and its three strata
 * undeleted. "Convert to Multi-layer" (setMultiLayer): row 0 moves to row 4 (Regen) with codes 4 /
 * 4S / V, row 0 is emptied and rows 1-3 are added. "Convert to Single Layer" (setSingleLayer): the
 * least developed non-empty row (highest index) becomes row 0 (codes I / S / V), the others are dropped.
 */
export function applyToggle(p: Fc328Polygon): Fc328Polygon {
  const label = toggleLabel(p);
  const rows = [...p.layers];
  if (label === ADD_LAYER) {
    rows[0] = {
      ...rows[0],
      strata: rows[0].strata.map((s, i) => ({
        ...s,
        deleted: false,
        added: i === INVENTORY ? true : s.added,
      })),
    };
    return setRows(p, rows);
  }
  if (label === TO_MULTI) {
    const next = CODES.map((_, r) => blankRow(r, r >= 1 && r <= 3));
    next[4] = withCodes(rows[0], 4);
    return setRows(p, next);
  }
  let survivor: Fc328LayerRow | undefined;
  for (let i = rows.length - 1; i >= 0 && !survivor; i--) {
    if (!rowEmpty(rows[i])) survivor = rows[i];
  }
  const next = CODES.map((_, r) => blankRow(r));
  if (survivor) next[0] = withCodes(survivor, 0);
  return setRows(p, next);
}

const mapStratum = (
  p: Fc328Polygon,
  row: number,
  s: number,
  fn: (st: Fc328Stratum) => Fc328Stratum,
): Fc328Polygon =>
  setRows(
    p,
    p.layers.map((r, ri) =>
      ri === row ? { ...r, strata: r.strata.map((st, si) => (si === s ? fn(st) : st)) } : r,
    ),
  );

/**
 * Add Layer of a missing row in multi-layer mode. Legacy replaced the whole row (losing its
 * silviculture / veteran layers); only the inventory layer is re-added here.
 */
export function addLayer(p: Fc328Polygon, row: number): Fc328Polygon {
  const next = mapStratum(p, row, INVENTORY, () => blankStratum(CODES[row][INVENTORY], true));
  return setRows(
    next,
    next.layers.map((r, i) => (i === row ? { ...r, added: true } : r)),
  );
}

/**
 * Add Silviculture Layer. Legacy set isNew on the existing object, so a deleted silviculture layer
 * could never come back; a fresh one is added here.
 */
export const addSilviculture = (p: Fc328Polygon, row: number) =>
  mapStratum(p, row, SILVICULTURE, () => blankStratum(CODES[row][SILVICULTURE], true));

/** Delete Layer (Layer.deleteForestCoverLayer): a blank, deleted stratum. */
export const deleteStratum = (p: Fc328Polygon, row: number, s: number) =>
  mapStratum(p, row, s, () => ({ ...blankStratum(CODES[row][s]), deleted: true }));

export const updateStratum = (
  p: Fc328Polygon,
  row: number,
  s: number,
  patch: Partial<Fc328Stratum>,
) => mapStratum(p, row, s, (st) => ({ ...st, ...patch }));

export const addSpecies = (p: Fc328Polygon, row: number, s: number) =>
  mapStratum(p, row, s, (st) => ({
    ...st,
    species: [
      ...st.species,
      { order: '', speciesCode: '', speciesPercent: '', age: '', height: '' },
    ],
  }));

export const deleteSpecies = (p: Fc328Polygon, row: number, s: number, k: number) =>
  mapStratum(p, row, s, (st) => ({ ...st, species: st.species.filter((_, i) => i !== k) }));

export const updateSpecies = (
  p: Fc328Polygon,
  row: number,
  s: number,
  k: number,
  patch: Partial<Fc328Species>,
) =>
  mapStratum(p, row, s, (st) => ({
    ...st,
    species: st.species.map((sp, i) => (i === k ? { ...sp, ...patch } : sp)),
  }));

export const addDamage = (p: Fc328Polygon, row: number, s: number) =>
  mapStratum(p, row, s, (st) => ({
    ...st,
    damageAgents: [...st.damageAgents, { damageAgentCode: '', damagePercent: '', area: '' }],
  }));

/** Delete Damage. Legacy posted the row index in selectedSpeciesIndex, so it deleted the wrong row; fixed. */
export const deleteDamage = (p: Fc328Polygon, row: number, s: number, k: number) =>
  mapStratum(p, row, s, (st) => ({
    ...st,
    damageAgents: st.damageAgents.filter((_, i) => i !== k),
  }));

export const updateDamage = (
  p: Fc328Polygon,
  row: number,
  s: number,
  k: number,
  patch: Partial<Fc328Damage>,
) =>
  mapStratum(p, row, s, (st) => ({
    ...st,
    damageAgents: st.damageAgents.map((d, i) => (i === k ? { ...d, ...patch } : d)),
  }));

export const addNma = (p: Fc328Polygon): Fc328Polygon => ({
  ...p,
  nonMappedAreas: [
    ...p.nonMappedAreas,
    { nonMappedAreaId: '', nonMappedArea: '', stockingStatusCode: '', stockingTypeCode: '' },
  ],
});

export const deleteNma = (p: Fc328Polygon, i: number): Fc328Polygon => ({
  ...p,
  nonMappedAreas: p.nonMappedAreas.filter((_, k) => k !== i),
});

export const updateNma = (p: Fc328Polygon, i: number, patch: Partial<Fc328Nma>): Fc328Polygon => ({
  ...p,
  nonMappedAreas: p.nonMappedAreas.map((n, k) => (k === i ? { ...n, ...patch } : n)),
});

// ── what the screen shows (results321OpenForestCovEdit.jsp layer loop) ──

export type LayerItem =
  { kind: 'stratum'; stratum: number; label: string } | { kind: 'addLayer'; label: string };

export interface RowPlan {
  row: number;
  /** "Add Silviculture Layer" shown (row 0 in single-layer mode, rows 1-4 in multi-layer mode). */
  addSilviculture: boolean;
  /** Disabled when the silviculture layer exists or the row's inventory layer was deleted. */
  addSilvicultureDisabled: boolean;
  items: LayerItem[];
}

/** The rows the screen shows, with their buttons and stratum editors. Nothing when the toggle is "Add Layer". */
export function layerPlan(p: Fc328Polygon): RowPlan[] {
  const label = toggleLabel(p);
  if (label === ADD_LAYER) return [];
  const plans: RowPlan[] = [];
  p.layers.forEach((row, r) => {
    const inv = row.strata[INVENTORY];
    if (rowEmpty(row) && !inv.deleted) return;
    const items: LayerItem[] = [];
    row.strata.forEach((st, s) => {
      const lbl = LAYER_LABELS[r * 3 + s];
      if (!stratumEmpty(st) && !st.deleted) items.push({ kind: 'stratum', stratum: s, label: lbl });
      else if (r > 0 && s === INVENTORY && label === TO_SINGLE)
        items.push({ kind: 'addLayer', label: lbl });
    });
    const addSilv = (label === TO_MULTI && r === 0) || (label === TO_SINGLE && r > 0);
    if (items.length === 0 && !addSilv) return;
    plans.push({
      row: r,
      addSilviculture: addSilv,
      addSilvicultureDisabled: !stratumEmpty(row.strata[SILVICULTURE]) || inv.deleted,
      items,
    });
  });
  return plans;
}

// ── polygons and pager ──

/** Add Polygon: a blank polygon, shown. */
export function addPolygon(polygons: Fc328Polygon[]): { polygons: Fc328Polygon[]; index: number } {
  const next = [...polygons, blankPolygon()];
  return { polygons: next, index: next.length - 1 };
}

/**
 * Delete Polygon (deleteCurrentPolygon): removes the shown polygon, steps back one; an empty forest
 * cover gets a blank polygon again (getCurrentPolygon).
 */
export function deletePolygon(
  polygons: Fc328Polygon[],
  index: number,
): { polygons: Fc328Polygon[]; index: number } {
  const next = polygons.filter((_, i) => i !== index);
  if (next.length === 0) return { polygons: [blankPolygon()], index: 0 };
  const at = index > 0 ? index - 1 : 0;
  return { polygons: next, index: Math.min(at, next.length - 1) };
}

/** getPolygonPagerLabel. */
export const pagerLabel = (index: number, count: number) =>
  `${count === 0 ? 0 : index + 1} of ${count} polygon${count === 1 ? '' : 's'}`;

/** enablePager(n): first/prev need a previous polygon, next/last a following one. */
export const pagerEnabled = (index: number, count: number) => ({
  back: count > 1 && index > 0,
  forward: count > 1 && index < count - 1,
});

// ── stocking status / type (StockingStatusTypeFilterTag, stockingStatusTypeFilter.js) ──

export interface XrefRow {
  status: string;
  statusLabel: string;
  type: string;
  typeLabel: string;
}

/** results.lookup.stockingStatusTypeXref rows: code "STATUS;TYPE", description "S - d;T - d". */
export function parseXref(entries: CodeEntry[]): XrefRow[] {
  return entries.map((e) => {
    const [status = '', type = ''] = e.code.split(';').map((t) => t.trim());
    const [statusLabel = status, typeLabel = type] = e.description.split(';').map((t) => t.trim());
    return { status, statusLabel, type, typeLabel };
  });
}

/** The status dropdown: each status once, in xref order. */
export function statusOptions(xref: XrefRow[]): { code: string; label: string }[] {
  const seen = new Set<string>();
  const out: { code: string; label: string }[] = [];
  for (const x of xref) {
    if (!seen.has(x.status)) {
      seen.add(x.status);
      out.push({ code: x.status, label: x.statusLabel });
    }
  }
  return out;
}

/** filterOnStockingCode: the types of the selected status, sorted; none when no status. */
export function typeOptions(xref: XrefRow[], status: string): { code: string; label: string }[] {
  if (!status) return [];
  const seen = new Set<string>();
  return xref
    .filter((x) => x.status === status && !seen.has(x.type) && seen.add(x.type))
    .map((x) => ({ code: x.type, label: x.typeLabel }))
    .sort((a, b) => `${a.code}:${a.label}`.localeCompare(`${b.code}:${b.label}`));
}

/** A status change keeps the type only if the new status allows it (selectValue('') otherwise). */
export const typeAfterStatusChange = (xref: XrefRow[], status: string, type: string) =>
  typeOptions(xref, status).some((t) => t.code === type) ? type : '';

// ── polygon field rules ──

/** displayExhibitASpatial: shown for a WL category; disabled (and so "N") with more than one polygon. */
export const exhibitAEnabled = (count: number) => count <= 1;

/** SiSpeciesEdit(): SI Species is enterable only when a Site Index is entered. */
export const siSpeciesEnabled = (p: Fc328Polygon) => p.siteIndex.trim().length > 0;
