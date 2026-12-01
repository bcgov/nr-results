import { postSearch } from '@/services/paged';

/** SIL67 criteria (backend ActivityCodeSearchRequest): the base is required on Search. */
export interface ActivityCodeSearchCriteria {
  silvBaseCode: string;
}

export const EMPTY_ACTIVITY_CODE_CRITERIA: ActivityCodeSearchCriteria = { silvBaseCode: '' };

/** One SIL67 row: a base/technique/method combination (SILV_ACTIVITY_XREF). */
export interface ActivityCodeSearchRow {
  silvBaseCode: string;
  silvTechniqueCode: string | null;
  silvMethodCode: string | null;
  silvActivityMeasurementCode: string | null;
  /** "base/technique/method" descriptions, missing parts omitted. */
  description: string | null;
}

export const searchActivityCodes = (criteria: ActivityCodeSearchCriteria, page: number) =>
  postSearch<ActivityCodeSearchCriteria, ActivityCodeSearchRow>(
    '/v1/results/activity-code-search',
    criteria,
    page,
  );
