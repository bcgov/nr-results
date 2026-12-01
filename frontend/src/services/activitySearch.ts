import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import { postSearch, type PagedResult } from '@/services/paged';

/** RESULTS105 criteria (backend ActivitySearchRequest). */
export interface ActivitySearchCriteria {
  orgUnit: string;
  distAdminZone: string;
  clientNumber: string;
  clientLocnCode: string;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  projectId: string;
  planCompDateFrom: string;
  planCompDateTo: string;
  /** U unassigned, A assigned, B both. */
  activityStatusInd: 'U' | 'A' | 'B';
  /** R results, P planned, B both. */
  resultsInd: 'R' | 'P' | 'B';
  openingPart1: string;
  openingPart2: string;
  openingPart3: string;
  openingPart4: string;
  licenseeNo: string;
  openingId: string;
  licenseeOpeningId: string;
  cuttingPermit: string;
  timberMark: string;
  actFundSrceCode: string;
  cutBlockId: string;
  fiaProjectId: string;
  openCategoryCode: string;
  includeOtherViewableCategories: boolean;
  sort: 'O' | 'L';
  /** "Activity Search and Select" mode: the project activities are picked for. */
  silvicultureProjectId: string;
}

export const EMPTY_ACTIVITY_CRITERIA: ActivitySearchCriteria = {
  orgUnit: '',
  distAdminZone: '',
  clientNumber: '',
  clientLocnCode: '',
  silvBaseCode: '',
  silvTechniqueCode: '',
  silvMethodCode: '',
  projectId: '',
  planCompDateFrom: '',
  planCompDateTo: '',
  activityStatusInd: 'B',
  resultsInd: 'R',
  openingPart1: '',
  openingPart2: '',
  openingPart3: '',
  openingPart4: '',
  licenseeNo: '',
  openingId: '',
  licenseeOpeningId: '',
  cuttingPermit: '',
  timberMark: '',
  actFundSrceCode: '',
  cutBlockId: '',
  fiaProjectId: '',
  openCategoryCode: '',
  includeOtherViewableCategories: false,
  sort: 'O',
  silvicultureProjectId: '',
};

/** One RESULTS105 row (an activity treatment unit). */
export interface ActivitySearchRow {
  openingDisp: string | null;
  forestFileId: string | null;
  cuttingPermitId: string | null;
  timberMark: string | null;
  cutBlockId: string | null;
  activityTreatmentUnitId: number;
  silvBaseCode: string | null;
  /** Actual code for results rows, planned code otherwise. */
  silvTechniqueCode: string | null;
  silvMethodCode: string | null;
  fiaProjectId: string | null;
  openCategoryCode: string | null;
  openingId: number;
  /** The project the activity is already assigned to, if any. */
  silvicultureProjectId: number | null;
  revisionCount: number | null;
  projectId: string | null;
  silvProjectStatusCode: string | null;
  /** NVL(completion, planned) as YYYY-MM-DD. */
  completionDate: string | null;
  resultsInd: string | null;
  distAdminZone: string | null;
  silvFundSrceCode: string | null;
}

export interface ActivitySearchResult extends PagedResult<ActivitySearchRow> {
  /** The searched client's name (legacy p_client_name), or "". */
  clientName: string;
}

export interface ActivitySearchDefaults {
  orgUnit: string;
  clientNumber: string;
  clientName: string;
  activityStatusInd: 'U' | 'A' | 'B';
  resultsInd: 'R' | 'P' | 'B';
  sort: 'O' | 'L';
  clientLocked: boolean;
}

export async function getActivitySearchDefaults(): Promise<ActivitySearchDefaults> {
  const res = await apiFetch('/v1/results/activity-search/defaults');
  if (!res.ok) throw await toRuleFailure(res, 'Unable to load the search screen.');
  return (await res.json()) as ActivitySearchDefaults;
}

/** Runs the search; `page` is 0-based, 50 rows per page as legacy. */
export const searchActivities = (criteria: ActivitySearchCriteria, page: number) =>
  postSearch<ActivitySearchCriteria, ActivitySearchRow>(
    '/v1/results/activity-search',
    criteria,
    page,
  ) as Promise<ActivitySearchResult>;
