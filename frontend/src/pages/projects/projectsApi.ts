import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import { postSearch, type PagedResult, type UiMessage } from '@/services/paged';

/** Legacy WebADE actions (ACTION_LNK grants) of the project screens. */
export const A520 = 'RESULTS520PROJECTSSEARCHACTION';
export const A521 = 'RESULTS521OPENINGPROJECTSACTION';
export const A525 = 'RESULTS525MAINTAINPROJECTACTION';
/** RESULTS317's Project Id magnifier (legacy searchProjectId). */
export const A317_SEARCH_PROJECT = 'RESULTS317MNTACTRSLTSACTION/searchProjectId';

/** RESULTS520 criteria (backend projects.Proj520Request). */
export interface ProjectSearchCriteria {
  searchProjectId: string;
  clientNumber: string;
  orgUnitNo: string;
  adminZone: string;
  dateSearchType: 'START' | 'COMPLETE' | 'UPDATE';
  dateFrom: string;
  dateTo: string;
  projectStatusCode: string;
  projectTypeCode: string;
  totalBidPriceFrom: string;
  totalBidPriceTo: string;
}

export const EMPTY_PROJECT_CRITERIA: ProjectSearchCriteria = {
  searchProjectId: '',
  clientNumber: '',
  orgUnitNo: '',
  adminZone: '',
  dateSearchType: 'START',
  dateFrom: '',
  dateTo: '',
  projectStatusCode: '',
  projectTypeCode: '',
  totalBidPriceFrom: '',
  totalBidPriceTo: '',
};

/** One RESULTS520 / RESULTS521 row (backend projects.SilvProjectRow). */
export interface ProjectRow {
  silvicultureProjectId: number;
  projectId: string;
  projectLocation: string;
  distAdminZone: string;
  startDate: string;
  completionDate: string;
  projectStatusCode: string;
  clientNumber: string;
  clientName: string;
  totalBidPrice: string;
}

/** RESULTS520 Clear / lookup defaults. */
export interface ProjectSearchDefaults {
  orgUnitNo: string;
  projectStatusCode: string;
}

async function json<T>(res: Response, fallback: string): Promise<T> {
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

const BASE = '/v1/results/projects';

/** RESULTS520 Search: every matching project on one page. */
export function searchProjects(
  criteria: ProjectSearchCriteria,
  page: number,
): Promise<PagedResult<ProjectRow>> {
  return postSearch(`${BASE}/search`, criteria, page);
}

/** RESULTS520 Clear defaults (a district user's org unit, status Planned). */
export async function getProjectSearchDefaults(): Promise<ProjectSearchDefaults> {
  return json(
    await apiFetch(`${BASE}/search/defaults`),
    'The search defaults could not be loaded.',
  );
}

/** RESULTS521: the projects with an activity on the opening. */
export async function getOpeningProjects(openingId: number): Promise<ProjectRow[]> {
  return json(
    await apiFetch(`/v1/results/openings/${encodeURIComponent(String(openingId))}/projects`),
    'The projects of the opening could not be loaded.',
  );
}

/** RESULTS525 project form (backend projects.Proj525Views.Project). */
export interface Project {
  silvicultureProjectId: number;
  projectId: string;
  projectParseId: string;
  silvBaseCode: string;
  fiscalYear: string;
  orgUnitNo: string;
  orgUnitCode: string;
  projectSequence: string;
  projectLocation: string;
  projectStatusCode: string;
  clientNumber: string;
  clientName: string;
  startDate: string;
  viewDate: string;
  coordinatorUserid: string;
  totalOverheadCost: string;
  crewContractHireCode: string;
  distAdminZone: string;
  unitBidCode: string;
  projectCommentsInd: string;
  avgUnitCost: string;
  avgUnitBidPrice: string;
  avgLabel: string;
  avgValue: string;
  totalPlannedOnsiteCost: string;
  totalActualOnsiteCost: string;
  onSiteCostLabel: string;
  onSiteCostValue: string;
  completedArea: string;
  completedTrees: string;
  completedPlots: string;
  remainingArea: string;
  remainingTrees: string;
  remainingPlots: string;
  totalBidPrice: string;
  completionDate: string;
  revisionCount: number;
}

/** One RESULTS525 Project Units row. */
export interface ProjectUnit {
  projectUnitId: string;
  openingMapsheet: string;
  activityTreatmentUnitId: number;
  openingId: number;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  distAdminZone: string;
  treatmentAmount: string;
  unitBidPrice: string;
  completionDate: string;
  actualTreatmentCost: string;
  atuRevisionCount: number;
}

/** RESULTS525 screen: the project (null = blank form), its units and the button facts. */
export interface ProjectScreen {
  project: Project | null;
  units: ProjectUnit[];
  /** getUserPermission: System Admin, district jurisdiction over the org unit, or a client number. */
  userPermission: boolean;
  /** Holds RESULTS_PROJECT_VIEW (Add New disabled). */
  projectView: boolean;
  messages: UiMessage[];
}

/** RESULTS525 Save body (backend Proj525Requests.Save). */
export interface ProjectSaveRequest {
  orgUnitNo: string;
  silvBaseCode: string;
  projectSequence: string;
  distAdminZone: string;
  projectLocation: string;
  clientNumber: string;
  projectStatusCode: string;
  viewDate: string;
  startDate: string;
  coordinatorUserid: string;
  unitBidCode: string;
  crewContractHireCode: string;
  totalOverheadCost: string;
  revisionCount: number | null;
}

const send = async (
  path: string,
  method: string,
  body: unknown,
  fallback: string,
): Promise<ProjectScreen> =>
  json(
    await apiFetch(path, {
      method,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }),
    fallback,
  );

/** RESULTS525 entry / Add New: a blank form with the user's permission. */
export async function getBlankProject(): Promise<ProjectScreen> {
  return json(await apiFetch(`${BASE}/new`), 'The project screen could not be loaded.');
}

/** RESULTS525 Details (from 520 / 521). */
export async function getProject(silvicultureProjectId: number): Promise<ProjectScreen> {
  return json(
    await apiFetch(`${BASE}/${encodeURIComponent(String(silvicultureProjectId))}`),
    'The project could not be loaded.',
  );
}

/** RESULTS525 Go: a project by its Project ID. */
export async function lookupProject(projectId: string): Promise<ProjectScreen> {
  return json(
    await apiFetch(`${BASE}/lookup?${new URLSearchParams({ projectId }).toString()}`),
    'The project could not be loaded.',
  );
}

/** RESULTS525 Save: a new project when `silvicultureProjectId` is null. */
export function saveProject(
  silvicultureProjectId: number | null,
  body: ProjectSaveRequest,
): Promise<ProjectScreen> {
  return silvicultureProjectId == null
    ? send(BASE, 'POST', body, 'The project could not be saved.')
    : send(`${BASE}/${silvicultureProjectId}`, 'PUT', body, 'The project could not be saved.');
}

/** RESULTS525 Delete. */
export function deleteProject(
  silvicultureProjectId: number,
  revisionCount: number,
): Promise<ProjectScreen> {
  return send(
    `${BASE}/${silvicultureProjectId}/delete`,
    'POST',
    { revisionCount },
    'The project could not be deleted.',
  );
}

/** RESULTS525 Project Units Save (the unit bid price). */
export function saveProjectUnit(
  silvicultureProjectId: number,
  atuId: number,
  unitBidPrice: string,
  atuRevisionCount: number,
): Promise<ProjectScreen> {
  return send(
    `${BASE}/${silvicultureProjectId}/units/${atuId}`,
    'PUT',
    { unitBidPrice, atuRevisionCount },
    'The project unit could not be saved.',
  );
}

/** RESULTS525 Project Units Remove (the activity leaves the project). */
export function removeProjectUnit(
  silvicultureProjectId: number,
  atuId: number,
  atuRevisionCount: number,
): Promise<ProjectScreen> {
  return send(
    `${BASE}/${silvicultureProjectId}/units/${atuId}/remove`,
    'POST',
    { atuRevisionCount },
    'The activity could not be removed from the project.',
  );
}

/** RESULTS525 Add Activity: the activities picked in RESULTS105 join the project. */
export function assignActivities(
  silvicultureProjectId: number,
  activityTreatmentUnitIds: number[],
  revisionCount: number,
): Promise<ProjectScreen> {
  return send(
    `${BASE}/${silvicultureProjectId}/units`,
    'POST',
    { activityTreatmentUnitIds, revisionCount },
    'The activities could not be added to the project.',
  );
}

/** Where RESULTS525 shows a project. */
export const maintainProjectPath = (silvicultureProjectId: number) =>
  `/projects/maintain/${silvicultureProjectId}`;
