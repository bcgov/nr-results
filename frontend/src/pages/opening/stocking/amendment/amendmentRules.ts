import type { BecFields } from '@/services/bgcSearch';

import type { AmdLayer, ApprovedSpecies, Declared } from './amendmentApi';

/** Legacy screen action; buttons are `${SCREEN}/<label>` (WebADE ACTION_LNK). */
export const SCREEN = 'RESULTS312SSAMENDRQSTACTION';
export const A = {
  saveSu: `${SCREEN}/Save_Su`,
  addSu: `${SCREEN}/Add_Su`,
  deleteSu: `${SCREEN}/Delete_Su`,
  save: `${SCREEN}/Save`,
  saveLayer: `${SCREEN}/Save Layer`,
  cancelLayer: `${SCREEN}/Cancel Layer`,
  deleteLayer: `${SCREEN}/Delete Layer`,
  convertToMulti: `${SCREEN}/Convert To Multi`,
  convertToSingle: `${SCREEN}/Convert To Single`,
  copyLayers: `${SCREEN}/Copy Layers`,
  savePreferred: `${SCREEN}/Save Preferred`,
  cancelPreferred: `${SCREEN}/Cancel Preferred`,
  updatePreferred: `${SCREEN}/Update Preferred`,
  deletePreferred: `${SCREEN}/Delete Preferred`,
  saveAcceptable: `${SCREEN}/Save Acceptable`,
  cancelAcceptable: `${SCREEN}/Cancel Acceptable`,
  updateAcceptable: `${SCREEN}/Update Acceptable`,
  deleteAcceptable: `${SCREEN}/Delete Acceptable`,
  deleteAmendment: `${SCREEN}/Delete Amendment`,
  searchStandards: `${SCREEN}/searchStandards`,
  searchBgc: `${SCREEN}/searchBgc`,
  back: `${SCREEN}/Back`,
  next: `${SCREEN}/next`,
  tab: (code: string) => `${SCREEN}/${code === 'I' ? 'TabLayerSingle' : `TabLayer${code}`}`,
} as const;

/** Legacy texts, verbatim. */
export const TEXT = {
  title: 'Stocking Standard Amendment Request',
  saveSuccess: 'Save successful.',
  deleteSuccess: 'Delete successful.',
  noRecords: 'No records found.',
  regimeChanged: 'Standards Regime ID has changed and has been overwritten.',
  confirmDelete: 'Are you sure you want to delete?',
  printLink: 'Click to Print This Page',
} as const;

/** Layer tab labels (results312Tabs.jsp). */
export const LAYER_TABS: [string, string][] = [
  ['I', 'Single'],
  ['4', 'Layer 4 - Regen'],
  ['3', 'Layer 3 - Sapling'],
  ['2', 'Layer 2 - Pole'],
  ['1', 'Layer 1 - Mature'],
];

/** The copy checkboxes, in legacy order (copyToLayerValues). */
export const COPY_CODES = ['4', '3', '2', '1'];

// ── changed vs approved (CompareTextField, ResultsBECControlTag, species rows) ──

/**
 * `resultsTags:compareText` / `compareSelect`: the value is shown in the
 * `changedtextfield` style when it is not equal (exact string compare) to the
 * approved value.
 */
export const isChanged = (value: string, approved: string | undefined): boolean =>
  value !== (approved ?? '');

/** ResultsBECControlTag.dataIsChanged: per BEC field, trimmed compare. */
export const becChanged = (
  value: BecFields,
  approved: BecFields | undefined,
): Record<keyof BecFields, boolean> => {
  const keys = Object.keys(value) as (keyof BecFields)[];
  return Object.fromEntries(
    keys.map((k) => [k, value[k].trim() !== (approved?.[k] ?? '').trim()]),
  ) as Record<keyof BecFields, boolean>;
};

/**
 * The species row styles of results312SsAmendRqstInclude.jsp: a species not
 * in the approved list (code compare ignoring case) shows code and value in
 * red; a different min height (ignoring case) shows the value in red.
 */
export function speciesStyle(
  code: string,
  minHeight: string,
  approved: ApprovedSpecies[],
): { codeChanged: boolean; valueChanged: boolean } {
  const match = approved.find((a) => a.silvTreeSpeciesCode.toLowerCase() === code.toLowerCase());
  if (!match) return { codeChanged: true, valueChanged: true };
  return {
    codeChanged: false,
    valueChanged: match.minHeight.toLowerCase() !== minHeight.toLowerCase(),
  };
}

// ── enablement (Results312ButtonManager / StockingStandardButtonManager / StockingStandardsAmndFieldManager) ──

export interface ButtonContext {
  /** OPENING status on the screen. */
  status: string;
  /** ResultsUser.hasAuthority(update). */
  update: boolean;
  /** `can(action) && editEnabled` (legacy getSaveEnabled = WebADE + opening security). */
  saveEnabled: (action: string) => boolean;
  /** WebADE `canPerformAction`. */
  can: (action: string) => boolean;
  spatialRequired: boolean;
  /** SUs in the pager, including one being added. */
  listSize: number;
  /** The shown SU's id ('' / null while adding). */
  ssuId: number | null;
  /** The selected tab's layer id exists (legacy layerIdExists). */
  layerIdExists: boolean;
}

/** isSaveSUButtonEnabled. */
export const saveSuEnabled = (c: ButtonContext) =>
  c.update && c.listSize >= 1 && c.status !== 'SUB' && c.saveEnabled(A.saveSu);

/** isAddSUButtonsEnabled with audit code AMD. */
export const addSuEnabled = (c: ButtonContext) =>
  c.update && !c.spatialRequired && c.status !== 'SUB' && c.saveEnabled(A.addSu);

/** isDeleteSUButtonsEnabled with audit code AMD. */
export const deleteSuEnabled = (c: ButtonContext) =>
  c.update &&
  c.ssuId != null &&
  !c.spatialRequired &&
  c.status !== 'SUB' &&
  c.saveEnabled(A.deleteSu);

/**
 * isSaveChildButtonsEnabled (checked with the "Save_Su" action, as legacy
 * did): layer Save/Cancel, species row Update/Delete, rationale Save. The
 * button's own action must also be granted (WebADE checked the posted action).
 */
export const saveChildEnabled = (c: ButtonContext, action: string) =>
  c.update && c.status !== 'SUB' && c.ssuId != null && c.saveEnabled(A.saveSu) && c.can(action);

/** isSaveLayerChildButtonsEnabled: Delete Layer, Convert, species Save/Cancel. */
export const saveLayerChildEnabled = (c: ButtonContext, action: string) =>
  saveChildEnabled(c, action) && c.layerIdExists;

/** Results312ButtonManager.isCopyLayerButtonEnabled: status AMD and any layer value (not the unit). */
export function copyEnabled(c: ButtonContext, layer: LayerValuesLike): boolean {
  const any = [
    layer.targetStocking,
    layer.minHorizontalDistance,
    layer.minPrefStockingStandard,
    layer.minStockingStandard,
    layer.residualBasalArea,
    layer.minPostSpacing,
    layer.maxPostSpacing,
    layer.maxConifer,
    layer.hghtRelativeToComp,
  ].some((v) => v.trim() !== '');
  return c.status === 'AMD' && any && c.can(A.copyLayers);
}

type LayerValuesLike = Pick<
  AmdLayer,
  | 'targetStocking'
  | 'minHorizontalDistance'
  | 'minPrefStockingStandard'
  | 'minStockingStandard'
  | 'residualBasalArea'
  | 'minPostSpacing'
  | 'maxPostSpacing'
  | 'maxConifer'
  | 'hghtRelativeToComp'
>;

/** Results312ButtonManager.getDeleteAmendmentEnabled. */
export const deleteAmendmentEnabled = (c: ButtonContext) =>
  c.status === 'AMD' && c.saveEnabled(A.deleteAmendment);

/** StockingStandardsAmndFieldManager over the shown SU's live declarations. */
export function fieldManager(d: Declared) {
  const rg = d.regenDeclaredDate !== '';
  const nr = d.noRegenDeclaredDate !== '';
  const fg = d.freeGrowDeclaredDate !== '';
  return {
    radios: !(rg || nr || fg),
    regenDelay: !(rg || nr),
    freeGrow: !(nr || fg),
    noRegen: !(rg || nr || fg),
    standardsId: !fg,
  };
}

/** setDefaultLayerId: the single layer, else 4, 3, 2, 1; "I" when there is none. */
export function defaultLayer(layerIds: Record<string, number>): string {
  for (const c of ['I', '4', '3', '2', '1']) if (layerIds[c] != null) return c;
  return 'I';
}

/** getShowSingleLayer: a single layer, or no layer 1-4 at all. */
export const showSingleLayer = (layerIds: Record<string, number>) =>
  layerIds.I != null || !['1', '2', '3', '4'].some((c) => layerIds[c] != null);

/** The convert button (getConvertValueLabel): blank or single tab converts to multi. */
export const convertsToMulti = (layerCode: string) => layerCode === '' || layerCode === 'I';

/** convertCommentText: line breaks collapse to paragraph breaks in the printer view. */
export const printerParagraphs = (comment: string): string[] =>
  comment.split(/[\r\n]+/).filter((p) => p !== '');

/** displayExhibitASpatial: "Include Exhibit A Spatial" shows only for a woodlot category (ends with WL). */
export const exhibitAShown = (openCategoryCode: string | null | undefined) =>
  (openCategoryCode ?? '').endsWith('WL');
