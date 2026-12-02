import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';

/** SIL56 criteria (backend OpeningSearchRequest). */
export interface OpeningSearchCriteria {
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
  blockStatus: string;
  openCategoryCode: string;
  openingStatusCode: string;
  dateType: '' | 'Disturbance' | 'Regen Delay' | 'Free Growing' | 'Update';
  dateFrom: string;
  dateTo: string;
  sortBy: 'O' | 'L';
  includeOtherViewableCategories: boolean;
}

export const EMPTY_CRITERIA: OpeningSearchCriteria = {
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
  blockStatus: '',
  openCategoryCode: '',
  openingStatusCode: '',
  dateType: '',
  dateFrom: '',
  dateTo: '',
  sortBy: 'O',
  includeOtherViewableCategories: false,
};

export interface OpeningSearchRow {
  forestFileId: string | null;
  cuttingPermitId: string | null;
  timberMark: string | null;
  cutBlockId: string | null;
  opening: string | null;
  disturbanceGrossArea: number | null;
  openCategoryCode: string | null;
  openingStatusCode: string | null;
  amendmentInd: string | null;
  openingId: number | null;
  licenseeOpeningId: string | null;
}

export interface OpeningSearchResult {
  content: OpeningSearchRow[];
  page: number;
  size: number;
  totalElements: number;
  clientName: string;
  messages: string[];
}

export interface OpeningSearchDefaults {
  orgUnitNo: string;
  clientNumber: string;
  clientName: string;
  sortBy: 'O' | 'L';
  clientLocked: boolean;
}

export async function getOpeningSearchDefaults(): Promise<OpeningSearchDefaults> {
  const res = await apiFetch('/v1/results/opening-search/defaults');
  if (!res.ok) throw await toRuleFailure(res, 'Unable to load the search screen.');
  return (await res.json()) as OpeningSearchDefaults;
}

/** Runs the search; `page` is 0-based, 50 rows per page as legacy. */
export async function searchOpenings(
  criteria: OpeningSearchCriteria,
  page: number,
): Promise<OpeningSearchResult> {
  const res = await apiFetch(`/v1/results/opening-search?page=${page}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(criteria),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The search could not be completed.');
  return (await res.json()) as OpeningSearchResult;
}
