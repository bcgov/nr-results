/** Legacy WebADE actions of the forest cover view screens; buttons are `${SCREEN}/<label>`. */
export const A320 = 'RESULTS320FORESTCOVSUMMACTION';
export const A320_DETAILS = `${A320}/Details`;
export const A320_NEW = `${A320}/fcNew`;
export const A320_HISTORY = `${A320}/fcHistory`;
export const A320_SEE_COMMENTS = `${A320}/seeComments`;
export const A320_FC_MAP = `${A320}/fcMap`;
export const A321 = 'RESULTS321OPENFORESTCOVACTION';
export const A321_EDIT = `${A321}/FCEdit`;
export const A321_SEE_COMMENTS = `${A321}/seeComments`;
export const A329 = 'RESULTS329FORESTCOVERHISTACTION';
export const A329_DETAILS = `${A329}/Details`;
export const A329_MAP = `${A329}/map`;

/** Legacy texts, verbatim. */
export const DELETE_SUCCESS = 'Delete successful.';
/** confirmDelete.js. */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';
/** results.web.error.usr.result_set_changed. */
export const RESULT_SET_CHANGED = 'The result set has changed since your last transaction.';

/** Legacy `pg:pager` with header.jsp `maxRecords = 50`. */
export const PAGE_SIZE = 50;

/** The forest cover tab of an opening. */
export const forestCoverPath = (openingId: number) => `/openings/${openingId}/forest-cover`;

/**
 * RESULTS321 for a polygon and/or an archived date (the contract the 330 Land Status screen uses:
 * `detail` for the current forest cover, `detail?landStatusDate=YYYY-MM-DD` for an archived one).
 */
export function detailPath(
  openingId: number,
  opts: { forestCoverId?: number | null; landStatusDate?: string | null } = {},
): string {
  const p = new URLSearchParams();
  if (opts.forestCoverId != null) p.set('forestCoverId', String(opts.forestCoverId));
  if (opts.landStatusDate) p.set('landStatusDate', opts.landStatusDate);
  const qs = p.toString();
  return `${forestCoverPath(openingId)}/detail${qs ? `?${qs}` : ''}`;
}

/** RESULTS328 for an existing forest cover, positioned on a polygon (legacy FCEdit). */
export const editPath = (openingId: number, forestCoverId: number) =>
  `${forestCoverPath(openingId)}/edit?forestCoverId=${encodeURIComponent(String(forestCoverId))}`;

/** RESULTS328 for a new forest cover submission (legacy fcNew). */
export const newPath = (openingId: number) => `${forestCoverPath(openingId)}/edit/new`;

/**
 * 329 Details (Results329ForestCoverHistAction): row 0 is the current forest cover (no date),
 * any other row the archived one for its land status day.
 */
export const historyDetailPath = (openingId: number, index: number, landStatusDate: string) =>
  detailPath(openingId, index === 0 ? {} : { landStatusDate: landStatusDate.slice(0, 10) });

/** 320 Comments: RESULTS131 for the opening, FORCOVER type (legacy seeComments, source OPEN). */
export const summaryCommentsPath = (openingId: number) =>
  `${forestCoverPath(openingId)}/comments/list?type=FORCOVER`;

/** 321 Comments: RESULTS131 for the opening, all types (legacy seeComments, source OPEN, no type). */
export const polygonCommentsPath = (openingId: number, forestCoverId: number) =>
  `${forestCoverPath(openingId)}/detail/${forestCoverId}/comments/list`;
