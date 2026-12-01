import type { CodeEntry } from '@/services/codeLists';

import type { Act317Activity, Act317Fields, Act317StockInput } from './act317Api';

/** Legacy screen action; buttons are `${SCREEN}/<label>`. */
export const SCREEN = 'RESULTS317MNTACTRSLTSACTION';
export const A = {
  save: `${SCREEN}/Save`,
  delete: `${SCREEN}/Delete`,
  searchMethod: `${SCREEN}/searchMethod`,
  seeComments: `${SCREEN}/seeComments`,
} as const;

/** results317MntActRslts.jsp confirmDeleteActivity. */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';
/** results317MntActRslts.jsp confirmRemove. */
export const CONFIRM_REMOVE =
  'Removal of this record will not auto delete the record from the database.\nIn order to delete the record you must SAVE before leaving the screen.\nDo you wish to continue?';

export type ActivityType = '' | 'COMPLETE' | 'PLANNED';

/** One row of the xref code lists as the filter tag wrote it (codes and labels split on `;`, trimmed, max 30). */
export interface XrefRow {
  codes: string[];
  labels: string[];
}

/** AbstractFilterTag.writeMatrix: split code and description on ';', trim each token and cut it to 30. */
export function parseXref(entries: CodeEntry[]): XrefRow[] {
  const split = (s: string | null) =>
    (s ?? '')
      .split(';')
      .filter((t) => t !== '')
      .map((t) => t.trim().slice(0, 30));
  return entries.map((e) => ({ codes: split(e.code), labels: split(e.description) }));
}

export interface Option {
  code: string;
  label: string;
}

/** dropdowns.js addToDropDown: the first occurrence of a code wins; a blank code is the blank option. */
function addUnique(list: Option[], code: string | undefined, label: string | undefined) {
  if (!code || list.some((o) => o.code === code)) return;
  list.push({ code, label: label ?? code });
}

/** The base list: every base of `results.lookup.baseTechMethXref` (the tag never used results.lookup.baseCodes). */
export function baseOptions(btm: XrefRow[]): Option[] {
  const out: Option[] = [];
  btm.forEach((r) => addUnique(out, r.codes[0], r.labels[0]));
  return out;
}

/** silvBaseTechMethFundFilter.js filterOnBase: the base's techniques. */
export function techniqueOptions(btm: XrefRow[], base: string): Option[] {
  const out: Option[] = [];
  btm.filter((r) => r.codes[0] === base).forEach((r) => addUnique(out, r.codes[1], r.labels[1]));
  return out;
}

/** filterOnTechnique: the base + technique's methods. */
export function methodOptions(btm: XrefRow[], base: string, technique: string): Option[] {
  const out: Option[] = [];
  btm
    .filter((r) => r.codes[0] === base && (r.codes[1] ?? '') === technique)
    .forEach((r) => addUnique(out, r.codes[2], r.labels[2]));
  return out;
}

/**
 * filterOnBase: the base's funding sources (`results.lookup.baseFundXref`: base;fund / baseLabel;fundLabel).
 * A row whose code has an empty part shifts in legacy too; only full rows are used here.
 */
export function fundOptions(bf: XrefRow[], base: string): Option[] {
  const out: Option[] = [];
  bf.filter((r) => r.codes[0] === base && r.codes.length >= 2).forEach((r) =>
    addUnique(out, r.codes[1], r.labels[1]),
  );
  return out;
}

/**
 * The filter tag's selectValue after filtering: a stored technique / method / fund that is not among the
 * filtered options leaves the blank option selected, so legacy saved it as blank. Reproduced.
 */
export function normalizeSelections(f: Act317Fields, btm: XrefRow[], bf: XrefRow[]): Act317Fields {
  if (btm.length === 0) return f;
  const has = (opts: Option[], v: string) => v === '' || opts.some((o) => o.code === v);
  const tech = has(techniqueOptions(btm, f.silvBaseCode), f.silvTechniqueCode)
    ? f.silvTechniqueCode
    : '';
  const method = has(methodOptions(btm, f.silvBaseCode, tech), f.silvMethodCode)
    ? f.silvMethodCode
    : '';
  const fund =
    bf.length === 0 || has(fundOptions(bf, f.silvBaseCode), f.silvFundSourceCode)
      ? f.silvFundSourceCode
      : '';
  return { ...f, silvTechniqueCode: tech, silvMethodCode: method, silvFundSourceCode: fund };
}

/** The base-specific section included by results317MntActRslts.jsp. */
export type Section = 'BASE' | 'DS' | 'JS' | 'PR' | 'PL' | 'SP' | 'SU';

export function sectionOf(base: string): Section {
  return (['DS', 'JS', 'PR', 'PL', 'SP', 'SU'] as const).find((b) => b === base) ?? 'BASE';
}

/**
 * displayForm (results317MntActRslts.jsp): what is shown.
 *
 * - `selection`: the Complete / Planned radio, while an opening is loaded and neither a base nor a type is chosen.
 * - `entry`: the entry form; hidden for a new activity until a type is chosen.
 * - `hidePlanned`: every element with id PLANNED (planned row, JS / PR / SP sections, SU min plots, PL spacing and
 *   Bid Price): for a new COMPLETE activity, or a saved activity without a planned date.
 * - `hideComplete`: the completion row of the main table, for a new PLANNED activity.
 */
export function display(
  isNew: boolean,
  base: string,
  type: ActivityType,
  loadedPlannedDate: string,
): { selection: boolean; entry: boolean; hidePlanned: boolean; hideComplete: boolean } {
  if (isNew || base === '') {
    return {
      selection: base === '' && type === '',
      entry: type !== '',
      hidePlanned: type === 'COMPLETE',
      hideComplete: type === 'PLANNED',
    };
  }
  return {
    selection: false,
    entry: true,
    hidePlanned: loadedPlannedDate === '',
    hideComplete: false,
  };
}

/** results317MntActRslts.jsp getPageTitle. */
export function pageTitle(resultsInd: string): string {
  if (resultsInd.toUpperCase() === 'Y') return ' - Complete';
  if (resultsInd.toUpperCase() === 'N') return ' - Planned';
  return '';
}

/** Results317FieldManager.getPlannedFieldsEnabled: not for a saved completed activity. */
export const plannedFieldsEnabled = (a: Act317Activity | null) =>
  !(a != null && a.resultsInd === 'Y' && a.activityTreatmentUnitId != null);

/** Results317FieldManager.getBaseCodesEnabled: only while no base is set. */
export const baseEnabled = (base: string) => base === '';

/**
 * The grid's blank row: PL rows default CBST Yes, the first DS row No (the JSPs); rows added by
 * createNextPlantingStockRow / blanked by deletePlantingStockRow check Yes (updateElement).
 */
export function blankRow(cbst: 'Y' | 'N' = 'Y'): Act317StockInput {
  return {
    silvTreeSpeciesCode: '',
    numberPlanted: '',
    plantedNoBeyondXferLimit: '',
    climateBasedSeedXferInd: cbst,
    sparRequestId: '',
    seedlotNumber: '',
    bidPricePerTree: '',
  };
}

/** A displayed grid row: the posted values plus the read-only SPAR stock attributes. */
export interface GridRow extends Act317StockInput {
  stockType: string;
  container: string;
  age: string;
}

export const blankGridRow = (cbst: 'Y' | 'N' = 'Y'): GridRow => ({
  ...blankRow(cbst),
  stockType: '',
  container: '',
  age: '',
});

/** The grid as loaded: the stock rows, or the one blank row the JSP rendered when there were none. */
export function initialGrid(a: Act317Activity | null, base: string): GridRow[] {
  const rows = a?.plantingStock ?? [];
  if (rows.length === 0) return [blankGridRow(base === 'DS' ? 'N' : 'Y')];
  return rows.map((r) => ({
    silvTreeSpeciesCode: r.silvTreeSpeciesCode,
    numberPlanted: r.numberPlanted,
    plantedNoBeyondXferLimit: r.plantedNoBeyondXferLimit,
    // The JSP checked Yes when the stored indicator was blank.
    climateBasedSeedXferInd: r.climateBasedSeedXferInd === 'N' ? 'N' : 'Y',
    sparRequestId: r.sparRequestId,
    seedlotNumber: r.seedlotNumber,
    bidPricePerTree: r.bidPricePerTree,
    stockType: r.seedlingStockTypeCode,
    container: r.seedlingContainerCode,
    age: r.seedlingStockAgeCode,
  }));
}

/**
 * The client-side Delete state for PL / DS (enableDelete, createNextPlantingStockRow, deletePlantingStockRow):
 * disabled once the grid shows more than one row, after a row is added or removed; enabled again when the last
 * row is blanked. Returns whether the grid blocks Delete.
 */
export const gridBlocksDeleteOnLoad = (base: string, rows: number) =>
  (base === 'PL' || base === 'DS') && rows > 1;

/** deletePlantingStockRow: several rows → the row goes; the last row is blanked instead. */
export function removeRow(
  rows: GridRow[],
  index: number,
): { rows: GridRow[]; blocksDelete: boolean } {
  if (rows.length > 1) return { rows: rows.filter((_, i) => i !== index), blocksDelete: true };
  return { rows: [blankGridRow('Y')], blocksDelete: false };
}

/** The empty form of a new activity. */
export const EMPTY_FIELDS: Act317Fields = {
  newActivityType: '',
  licenseeId: '',
  silvBaseCode: '',
  silvTechniqueCode: '',
  silvMethodCode: '',
  silvObjectiveCode1: '',
  silvObjectiveCode2: '',
  silvObjectiveCode3: '',
  silvFundSourceCode: '',
  plannedDate: '',
  plannedTreatmentAmount: '',
  plannedTreatmentCost: '',
  completionDate: '',
  treatmentAmount: '',
  actualTreatmentCost: '',
  fiaProjectId: '',
  projectId: '',
  targetPreparedSpots: '',
  totalStemsPerHa: '',
  stemsToPrune: '',
  pruneHeight: '',
  pruningMinCrownPct: '',
  minAcceptableDensity: '',
  interTreeTargetDistance: '',
  interTreeMinDistance: '',
  interTreeVariation: '',
  maxTreesPerPlot: '',
  maxTreesPerHa: '',
  surveyNumPlots: '',
  surveyMinPlotsPerStratum: '',
};

/** The form of a loaded activity. */
export function fieldsOf(a: Act317Activity | null, type: ActivityType): Act317Fields {
  if (!a) return { ...EMPTY_FIELDS, newActivityType: type };
  return {
    newActivityType: '',
    licenseeId: a.licenseeId,
    silvBaseCode: a.silvBaseCode,
    silvTechniqueCode: a.silvTechniqueCode,
    silvMethodCode: a.silvMethodCode,
    silvObjectiveCode1: a.silvObjectiveCode1,
    silvObjectiveCode2: a.silvObjectiveCode2,
    silvObjectiveCode3: a.silvObjectiveCode3,
    silvFundSourceCode: a.silvFundSourceCode,
    plannedDate: a.plannedDate,
    plannedTreatmentAmount: a.plannedTreatmentAmount,
    plannedTreatmentCost: a.plannedTreatmentCost,
    completionDate: a.completionDate,
    treatmentAmount: a.treatmentAmount,
    actualTreatmentCost: a.actualTreatmentCost,
    fiaProjectId: a.fiaProjectId,
    projectId: a.projectId,
    targetPreparedSpots: a.targetPreparedSpots,
    totalStemsPerHa: a.totalStemsPerHa,
    stemsToPrune: a.stemsToPrune,
    pruneHeight: a.pruneHeight,
    pruningMinCrownPct: a.pruningMinCrownPct,
    minAcceptableDensity: a.minAcceptableDensity,
    interTreeTargetDistance: a.interTreeTargetDistance,
    interTreeMinDistance: a.interTreeMinDistance,
    interTreeVariation: a.interTreeVariation,
    maxTreesPerPlot: a.maxTreesPerPlot,
    maxTreesPerHa: a.maxTreesPerHa,
    surveyNumPlots: a.surveyNumPlots,
    surveyMinPlotsPerStratum: a.surveyMinPlotsPerStratum,
  };
}

/** `?pl=` of the route (legacy `?PL=COMPLETE|PLANNED`), any case. */
export function typeOf(pl: string | null): ActivityType {
  const v = (pl ?? '').toUpperCase();
  return v === 'COMPLETE' || v === 'PLANNED' ? v : '';
}

/**
 * Sil67 processMethodSearchResults: the picked base / technique / method are taken only when the form's base is
 * blank or the same base.
 */
export function applyActivityCode(
  f: Act317Fields,
  row: { silvBaseCode: string; silvTechniqueCode: string | null; silvMethodCode: string | null },
): Act317Fields {
  if (!row.silvBaseCode) return f;
  if (f.silvBaseCode !== '' && f.silvBaseCode !== row.silvBaseCode) return f;
  return {
    ...f,
    silvBaseCode: row.silvBaseCode,
    silvTechniqueCode: row.silvTechniqueCode ?? '',
    silvMethodCode: row.silvMethodCode ?? '',
  };
}
