import type { ActivityRow } from './activitiesApi';

/** Legacy screen actions; buttons are `${SCREEN}/<label>`. */
export const A315 = 'RESULTS315ACTIVITIESACTION';
export const A315_DETAILS = `${A315}/Details`;
export const A315_DELETE = `${A315}/Delete`;
export const A315_COPY_REGIME = `${A315}/Copy Regime`;
export const A315_ADD_ACTIVITY = `${A315}/Add Activity`;
export const A315_ADD_DISTURBANCE = `${A315}/Add Disturbance`;
export const A315_SEE_COMMENTS = `${A315}/seeComments`;
export const A315_SEE_TRIAL_COMMENTS = `${A315}/seeTrialComments`;

export const A316 = 'RESULTS316DISTURBRSLTSACTION';
export const A316_SAVE = `${A316}/Save`;
export const A316_DELETE = `${A316}/Delete`;
export const A316_SEARCH_SYSTEM = `${A316}/searchSystem`;
export const A316_SEE_COMMENTS = `${A316}/seeComments`;

/** Legacy texts, verbatim. */
export const DELETE_SUCCESS = 'Delete successful.';
export const SAVE_SUCCESS = 'Save successful.';
/** results315Activities.jsp confirmRemove. */
export const CONFIRM_REMOVE = 'Do you wish to delete this activity?';
/** confirmDelete.js (316 Delete). */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';

/** Legacy `pg:pager` with header.jsp `maxRecords = 50`. */
export const PAGE_SIZE = 50;

export interface ActivityButtons {
  details: boolean;
  /** The row Delete is visible (hidden, not just disabled, for RET). */
  showDelete: boolean;
  delete: boolean;
  copyRegime: boolean;
  addActivity: boolean;
  addDisturbance: boolean;
}

/**
 * `Results315ActivitiesForm` (:238-295): Details needs a loaded opening not AMG; Delete is shown unless RET and
 * enabled, like Copy Regime / Add Activity / Add Disturbance, when the opening is loaded, not RET or AMG, and the
 * user may save that action on this opening (getSaveEnabled = WebADE action + opening security).
 */
export function activityButtons(
  status: string | null | undefined,
  openingLoaded: boolean,
  saveEnabled: (action: string) => boolean,
): ActivityButtons {
  const s = status ?? '';
  const open = openingLoaded && s !== 'RET' && s !== 'AMG';
  return {
    details: openingLoaded && s !== 'AMG',
    showDelete: s !== 'RET',
    delete: open && saveEnabled(A315_DELETE),
    copyRegime: open && saveEnabled(A315_COPY_REGIME),
    addActivity: open && saveEnabled(A315_ADD_ACTIVITY),
    addDisturbance: open && saveEnabled(A315_ADD_DISTURBANCE),
  };
}

/** The client-only Activity Status select (`ACTIVITY_TYPE`). */
export type StatusFilter = 'BOTH' | 'COMPLETE' | 'PLANNED';

/**
 * `doFilter()` with `ResultsRowTag`: a row with `results_ind` Y is a COMPLETE row, N a PLANNED row; any other
 * value gets no row id and is never hidden.
 */
export function filterRows(rows: ActivityRow[], filter: StatusFilter): ActivityRow[] {
  if (filter === 'COMPLETE') return rows.filter((r) => r.resultsInd.toUpperCase() !== 'N');
  if (filter === 'PLANNED') return rows.filter((r) => r.resultsInd.toUpperCase() !== 'Y');
  return rows;
}

/**
 * Details (legacy `Results315ActivitiesAction` "Details"): base DN opens RESULTS316, any other base RESULTS317
 * (which reads the completed / planned state from the activity itself).
 */
export function detailsPath(
  openingId: number,
  row: { activityTreatmentUnitId: number; silvBaseCode: string },
) {
  const kind = row.silvBaseCode === 'DN' ? 'disturbance' : 'activity';
  return `/openings/${openingId}/activities/${kind}/${row.activityTreatmentUnitId}`;
}
