import { postSearch } from '@/services/paged';

/** RESULTS120 criteria (backend ObjectiveSearchRequest); blank base lists every pair. */
export interface ObjectiveSearchCriteria {
  silvBaseCode: string;
}

export const EMPTY_OBJECTIVE_CRITERIA: ObjectiveSearchCriteria = { silvBaseCode: '' };

/** One RESULTS120 row: description is "base description / objective description". */
export interface ObjectiveSearchRow {
  silvBaseCode: string;
  silvObjectiveCode: string;
  description: string | null;
}

export const searchObjectives = (criteria: ObjectiveSearchCriteria, page: number) =>
  postSearch<ObjectiveSearchCriteria, ObjectiveSearchRow>(
    '/v1/results/objective-search',
    criteria,
    page,
  );
