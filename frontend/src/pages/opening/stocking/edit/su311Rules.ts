/**
 * RESULTS311 client rules (docs/legacy/screens.md S311 "Client-side JS (311)", business-rules-java.md §4.4):
 * the field locks of Results311FieldManager / StockingStandardsAmndFieldManager, the button rules of
 * StockingStandardButtonManager / Results311ButtonManager, JS clearRegenObligations, the default layer and the
 * Convert label. The server enforces the same locks (backend Su311Locks).
 */

export type Su311Code = 'COR' | 'VAR' | 'MIN' | 'SPA';

/** Route `?mode=` values (310's buttons) by audit code. */
export const MODE_SLUGS: Record<string, Su311Code> = {
  correction: 'COR',
  variation: 'VAR',
  minor: 'MIN',
  siteplan: 'SPA',
};

/** getPageTitle(). */
export const PAGE_TITLES: Record<Su311Code, string> = {
  COR: 'Correction',
  VAR: 'Approved Variation',
  MIN: 'Minor Amendment',
  SPA: 'Site Plan Amendment',
};

export interface Declared {
  regen: string;
  freeGrow: string;
  noRegen: string;
}

const has = (s: string | null | undefined) => !!s && s.trim() !== '';

/** getEnableChildPanels: off in MIN (the header regime GET never sets). SU and Max Soil Disturbance. */
export const childPanels = (mode: Su311Code) => mode !== 'MIN';

export interface FieldLocks {
  childPanels: boolean;
  standardsRegimeId: boolean;
  offsetRadios: boolean;
  regenOffset: boolean;
  regenEarlyLate: boolean;
  noRegenEarlyLate: boolean;
}

/** Which header fields are enabled (true) for the mode and the SU's declared milestones. */
export function fieldLocks(mode: Su311Code, d: Declared): FieldLocks {
  const child = childPanels(mode);
  return {
    childPanels: child,
    standardsRegimeId: (mode === 'SPA' || mode === 'MIN') && !has(d.freeGrow),
    offsetRadios: child && !(has(d.regen) || has(d.noRegen) || has(d.freeGrow)),
    regenOffset: child && !(has(d.regen) || has(d.noRegen)),
    regenEarlyLate: child && !(has(d.noRegen) || has(d.freeGrow)),
    noRegenEarlyLate: child && !(has(d.regen) || has(d.noRegen) || has(d.freeGrow)),
  };
}

/** isAddSUButtonsEnabled / isDeleteSUButtonsEnabled (with an SU for Delete). */
export const addSuAllowed = (mode: Su311Code, spatialRequired: boolean) =>
  !spatialRequired && (mode === 'COR' || mode === 'SPA');

/** isSaveChildButtonsEnabled: layer and species edits, not in MIN. */
export const childEditsAllowed = (mode: Su311Code) => mode !== 'MIN';

export interface Obligations {
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
}

/**
 * JS clearRegenObligations(v): 'N' blanks Regen Delay and Free Growing Early / Late; 'Y' blanks No Regen
 * Early / Late (the server's clearStaleRegenValues does the same on save).
 */
export function clearRegenObligations<T extends Obligations>(f: T, v: 'Y' | 'N'): T {
  return v === 'N'
    ? {
        ...f,
        regenObligationInd: 'N',
        regenDelayOffsetYrs: '',
        freeGrowEarlyOffsetYrs: '',
        freeGrowLateOffsetYrs: '',
      }
    : { ...f, regenObligationInd: 'Y', noRegenEarlyOffsetYrs: '', noRegenLateOffsetYrs: '' };
}

/** setDefaultLayer: Single when it exists, else the first of 4, 3, 2, 1; '' with none. */
export function defaultLayer(codes: string[]): string {
  for (const c of ['I', '4', '3', '2', '1']) if (codes.includes(c)) return c;
  return '';
}

/** getShowSingleLayer: a Single layer, or no layer at all. */
export const isSingleLayer = (codes: string[]) =>
  codes.includes('I') || !['1', '2', '3', '4'].some((c) => codes.includes(c));

/** getConvertValueLabel: Multi when the selected tab is blank or Single, else Single. */
export const convertDirection = (selected: string): 'MULTI' | 'SINGLE' =>
  selected === '' || selected === 'I' ? 'MULTI' : 'SINGLE';

/** Results311ButtonManager.isCopyLayerButtonEnabled: the layer has any stocking value (not the unit). */
export function copyEnabled(l: Record<string, string> | null): boolean {
  if (!l) return false;
  return [
    'targetStocking',
    'minHorizontalDistance',
    'minPrefStockingStandard',
    'minStockingStandard',
    'residualBasalArea',
    'minPostSpacing',
    'maxPostSpacing',
    'maxConifer',
    'hghtRelativeToComp',
  ].some((k) => has(l[k]));
}

/** Layer tab labels (screens.md "Layer codes"). */
export const LAYER_LABELS: Record<string, string> = {
  'I': 'Single',
  '4': 'Layer 4 - Regen',
  '3': 'Layer 3 - Sapling',
  '2': 'Layer 2 - Pole',
  '1': 'Layer 1 - Mature',
};

/** displayExhibitASpatial: "Include Exhibit A Spatial" shows only for a woodlot category (ends with WL). */
export function exhibitAShown(openCategoryCode: string | null | undefined): boolean {
  return (openCategoryCode ?? '').endsWith('WL');
}
