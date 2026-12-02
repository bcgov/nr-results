import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_BEC, type BecFields } from '@/services/bgcSearch';
import type { PagedResult } from '@/services/paged';

/** RESULTS110 criteria (backend StandardsUnitSearchRequest). */
export interface StandardsUnitSearchCriteria extends BecFields {
  orgUnitNo: string;
  clientNumber: string;
  clientLocnCode: string;
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
  forestFileId: string;
  openingId: string;
  licenseeOpeningId: string;
  cuttingPermitId: string;
  timberMark: string;
  cutBlockId: string;
  openCategoryCode: string;
  standardsId: string;
  /** '' / D Disturbance / RD Regen Delay / FG Free Growing */
  dateType: '' | 'D' | 'RD' | 'FG';
  dateFrom: string;
  dateTo: string;
  sortBy: 'O' | 'L';
  includeOtherViewableCategories: boolean;
}

export const EMPTY_STD_UNIT_CRITERIA: StandardsUnitSearchCriteria = {
  orgUnitNo: '',
  clientNumber: '',
  clientLocnCode: '',
  openingNumber1: '',
  openingNumber2: '',
  openingNumber3: '',
  openingNumber4: '',
  forestFileId: '',
  openingId: '',
  licenseeOpeningId: '',
  cuttingPermitId: '',
  timberMark: '',
  cutBlockId: '',
  openCategoryCode: '',
  standardsId: '',
  ...EMPTY_BEC,
  dateType: '',
  dateFrom: '',
  dateTo: '',
  sortBy: 'O',
  includeOtherViewableCategories: false,
};

/** One row per standards unit and stocking layer. */
export interface StandardsUnitSearchRow {
  forestFileId: string;
  cuttingPermitId: string;
  timberMark: string;
  cutBlockId: string;
  opening: string;
  openingNumber: string;
  standardsRegimeId: number | null;
  /** The SU label (e.g. "A"). */
  standardsUnitId: string;
  stockingLayerCode: string;
  netArea: number | null;
  regenDelayOffsetYrs: number | null;
  freeGrowingEarlyOffsetYrs: number | null;
  freeGrowingLateOffsetYrs: number | null;
  targetStocking: number | null;
  minStockingStandard: number | null;
  preferredSpecies: string;
  openCategoryCode: string;
  openingId: number | null;
}

/** A 50-row page plus the "Name:" of the searched client. */
export interface StandardsUnitSearchResult extends PagedResult<StandardsUnitSearchRow> {
  clientName: string;
}

export interface StandardsUnitSearchDefaults {
  orgUnitNo: string;
  clientNumber: string;
  clientName: string;
  sortBy: 'O' | 'L';
  clientLocked: boolean;
}

export async function getStandardsUnitSearchDefaults(): Promise<StandardsUnitSearchDefaults> {
  const res = await apiFetch('/v1/results/standards-unit-search/defaults');
  if (!res.ok) throw await toRuleFailure(res, 'Unable to load the search screen.');
  return (await res.json()) as StandardsUnitSearchDefaults;
}

/** Runs the search; `page` is 0-based, 50 rows per page as legacy. */
export async function searchStandardsUnits(
  criteria: StandardsUnitSearchCriteria,
  page: number,
): Promise<StandardsUnitSearchResult> {
  const res = await apiFetch(`/v1/results/standards-unit-search?page=${page}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(criteria),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The search could not be completed.');
  return (await res.json()) as StandardsUnitSearchResult;
}
