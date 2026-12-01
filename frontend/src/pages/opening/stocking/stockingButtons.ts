import type { ChangeMode, Ssu310Unit } from './stockingApi';

/** RESULTS310 screen entry action. */
export const A310 = 'RESULTS310STOCKINGSTDSACTION';
export const A310_VARIATION = `${A310}/Approved Variation`;
/** Site Plan Amendment's enable check used this label ("Minor Amendment"); the request was "Site Plan Amendment". */
export const A310_MINOR = `${A310}/Minor Amendment`;
export const A310_SITE_PLAN = `${A310}/Site Plan Amendment`;
export const A310_CORRECTION = `${A310}/Correction`;
export const A310_MAJOR = `${A310}/Major Amendment`;
export const A310_AMENDMENT_REQUEST = `${A310}/Amendment Request`;
export const A310_SUBMIT = `${A310}/Submit Amendment`;
export const A310_SEE_COMMENTS = `${A310}/seeComments`;
/** RESULTS313 entry ("SU History" link). */
export const A313 = 'RESULTS313STDSHISTORYACTION';
export const A313_DETAILS = `${A313}/Details`;
/** RESULTS314 entry. */
export const A314 = 'RESULTS314STDSHISTORYDETAILACTION';
/** The FSP link target (legacy fspLnkAction.do). */
export const FSP_LINK_ACTION = 'FSPLNKACTION';

/** What the 310 button rules read (legacy Results310StockingStdsForm / Results310ButtonManager). */
export interface ButtonFacts {
  /** OPENING.OPENING_STATUS_CODE as loaded. */
  status: string;
  /** The SU on show, or null when the opening has none. */
  unit: Ssu310Unit | null;
  /** RESULTS_IS_SPATIAL_REQUIRED ('Y'). */
  spatialRequired: boolean;
  /** `useOpening().saveEnabled`: WebADE action && opening security (getSaveEnabled). */
  saveEnabled: (action: string) => boolean;
}

export interface ButtonState {
  shown: boolean;
  enabled: boolean;
}

/** Every 310 button is disabled when the opening is retired or amalgamated (form :339-425). */
const retiredOrAmalgamated = (s: string) => s === 'RET' || s === 'AMG';
const hasSu = (f: ButtonFacts) => !!f.unit;
const hasRegime = (f: ButtonFacts) => !!f.unit?.standardsRegimeId;
/** "If no SU for the opening then only if no spatial is required." */
const noSuButSpatial = (f: ButtonFacts) => !hasSu(f) && f.spatialRequired;
/** milestoneDatesAcceptable(): no FG milestone of the shown SU past its due late month. */
const milestoneDatesAcceptable = (f: ButtonFacts) => !f.unit?.fgDueLatePassed;

/**
 * The 310 buttons (docs/legacy/business-rules-java.md §4.3; Results310ButtonManager.java:58-206,
 * Results310StockingStdsForm.java:284-425). The site-plan group (Approved Variation, Site Plan
 * Amendment) shows when the SU has a regime, the silviculture group (Correction, Minor Amendment)
 * when it has none (or there is no SU).
 */
export function buttonStates(
  f: ButtonFacts,
): Record<ChangeMode | 'amendment' | 'submit', ButtonState> {
  const s = f.status;
  const open = !retiredOrAmalgamated(s);
  const app = s === 'APP';
  return {
    // isVariationButtonEnabled("Approved Variation")
    variation: {
      shown: hasRegime(f),
      enabled:
        open &&
        milestoneDatesAcceptable(f) &&
        hasSu(f) &&
        hasRegime(f) &&
        app &&
        f.saveEnabled(A310_VARIATION),
    },
    // isSitePlanMinAmendButtonEnabled("Minor Amendment")
    siteplan: {
      shown: hasRegime(f),
      enabled: open && !noSuButSpatial(f) && hasRegime(f) && app && f.saveEnabled(A310_MINOR),
    },
    // isCorrectionButtonEnabled("Correction")
    correction: {
      shown: !hasRegime(f),
      enabled: open && !noSuButSpatial(f) && !hasRegime(f) && app && f.saveEnabled(A310_CORRECTION),
    },
    // isSilvCulturAmendButtonEnabled("Minor Amendment")
    minor: {
      shown: !hasRegime(f),
      enabled: open && hasSu(f) && !hasRegime(f) && app && f.saveEnabled(A310_MINOR),
    },
    // isMajorAmendmentButtonEnabled / getAmendmentApprovalRequiredEnabled("Major Amendment")
    amendment: {
      shown: true,
      enabled:
        open &&
        milestoneDatesAcceptable(f) &&
        (s === 'SUB' || s === 'AMD' || app) &&
        !hasRegime(f) &&
        !noSuButSpatial(f) &&
        f.saveEnabled(A310_MAJOR),
    },
    // getShowSubmitButton / isSubmitAmendmentButtonEnabled("Submit Amendment")
    submit: {
      shown: s === 'AMD' || s === 'SUB',
      enabled: open && s === 'AMD' && f.saveEnabled(A310_SUBMIT),
    },
  };
}

/** "Amendment Proposed" link: shown while the opening is AMD or SUB (getShowAmendmentProposedLink). */
export const showAmendmentProposed = (status: string) => status === 'AMD' || status === 'SUB';

/**
 * "Comment:" is a link when the SU has comments or the opening is neither RET nor AMG
 * (results310StockingStds.jsp:84-93); legacy's link submitted seeComments.
 */
export const commentIsLink = (unit: Ssu310Unit, status: string) =>
  unit.commentYn.toUpperCase() === 'Y' || !retiredOrAmalgamated(status);

/**
 * The SU comments (RESULTS131) of the Comment link: legacy seeComments put source SU, the SU id
 * and RESULTS_GET_COMMENT_CODE (the type of the SU's first comment) in the bucket, so the list
 * opened on that type.
 */
export function commentsPath(unit: Ssu310Unit): string {
  const type = unit.silvCommentTypeCd ? `?type=${encodeURIComponent(unit.silvCommentTypeCd)}` : '';
  return `comments/${unit.stockingStandardUnitId}/list${type}`;
}

/** The 311 route of a mode button (`edit?suId=&mode=`); with no SU, Correction adds the first one. */
export function editPath(mode: ChangeMode, unit: Ssu310Unit | null): string {
  const p = new URLSearchParams();
  if (unit) p.set('suId', String(unit.stockingStandardUnitId));
  p.set('mode', mode);
  return `edit?${p.toString()}`;
}

/** The 312 route (`amendment?suId=`). */
export function amendmentPath(unit: Ssu310Unit | null): string {
  return unit ? `amendment?suId=${unit.stockingStandardUnitId}` : 'amendment';
}

/**
 * The pager position on entry: `?suId=` (STOCKING_STANDARD_UNIT_ID) or `?su=` (the SU label, as
 * RESULTS110 Details and legacy Go positioned it, trimmed and case-insensitive); else the first SU.
 */
export function initialIndex(units: Ssu310Unit[], suId: string | null, su: string | null): number {
  if (suId) {
    const i = units.findIndex((u) => String(u.stockingStandardUnitId) === suId);
    if (i >= 0) return i;
  }
  if (su) {
    const want = su.trim().toUpperCase();
    const i = units.findIndex((u) => u.standardsUnitId.trim().toUpperCase() === want);
    if (i >= 0) return i;
  }
  return 0;
}
