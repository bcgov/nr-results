import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** One "FSP ID:" link (backend Ssu310FspLink): legacy fspLnkAction.do?fsp_id=X&amd_num=N. */
export interface Ssu310FspLink {
  fspId: string;
  amendmentNumber: string;
}

/** One SU of the RESULTS310 cursor (backend Ssu310Unit); '' for NULL. */
export interface Ssu310Unit {
  stockingStandardUnitId: number;
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  expiryDate: string;
  bgcZoneCode: string;
  bgcSubzoneCode: string;
  bgcVariant: string;
  bgcPhase: string;
  becSiteSeries: string;
  becSiteType: string;
  becSeral: string;
  regenObligationInd: string;
  openingAmendmentNumber: string;
  standardsRegimeId: string;
  standardsRegimeName: string;
  additionalStandards: string;
  additionalStandardsYn: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  regenDelayOffsetYrs: string;
  freeGrowingEarlyOffsetYrs: string;
  freeGrowingLateOffsetYrs: string;
  revisionCountSsu: string;
  stockingEcologyId: string;
  revisionCountSe: string;
  fspIdList: string;
  fspLinks: Ssu310FspLink[];
  attachmentsYn: string;
  stdsRegimeIdDisplayOnly: string;
  regenDate: string;
  commentYn: string;
  silvCommentTypeCd: string;
  /** An FG milestone of this SU is past the first day of its due late month (milestoneDatesAcceptable false). */
  fgDueLatePassed: boolean;
}

/** RESULTS310 (backend Ssu310Screen). */
export interface Ssu310Screen {
  openingStatusCode: string;
  approveDate: string;
  openingRevisionCount: number | null;
  spatialRequiredInd: string;
  units: Ssu310Unit[];
}

/** One row of the RESULTS310 layer grid (backend Ssu310Layer). */
export interface Ssu310Layer {
  layer: string;
  preferredSpecies: string;
  acceptableSpecies: string;
  targetStocking: string;
  minStockingStandard: string;
  minPrefStockingStandard: string;
  minHorizontalDistance: string;
  residualBasalArea: string;
  minPostSpacing: string;
  maxPostSpacing: string;
  maxConifer: string;
  htToComp: string;
}

/** A RESULTS310 write button's outcome (backend Ssu310ActionResult). */
export interface Ssu310ActionResult {
  written: boolean;
  messages: { kind: 'INFO' | 'ERROR'; text: string }[];
}

/** The four "No Approval Required" buttons: backend endpoint per 311 route mode. */
export const CHANGE_ENDPOINT = {
  variation: 'approved-variation',
  siteplan: 'site-plan-amendment',
  correction: 'correction',
  minor: 'minor-amendment',
} as const;

export type ChangeMode = keyof typeof CHANGE_ENDPOINT;

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/stocking-standards`;

async function json<T>(res: Response, fallback: string): Promise<T> {
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

/** RESULTS310 GET (tab entry, Go, every pager move). */
export async function getStockingStandards(openingId: number): Promise<Ssu310Screen> {
  return json(await apiFetch(base(openingId)), 'The stocking standards could not be loaded.');
}

/** RESULTS_310_SUB_LAYER for the SU on show. */
export async function getSuLayers(
  openingId: number,
  stockingStandardUnitId: number,
): Promise<Ssu310Layer[]> {
  return json(
    await apiFetch(
      `${base(openingId)}/units/${encodeURIComponent(String(stockingStandardUnitId))}/layers`,
    ),
    'The layers could not be loaded.',
  );
}

/** A mode button's server step: rejects with the legacy message unless the opening is APP. */
export async function checkChangeMode(openingId: number, mode: ChangeMode): Promise<void> {
  const res = await apiFetch(`${base(openingId)}/${CHANGE_ENDPOINT[mode]}`, { method: 'POST' });
  if (!res.ok) throw await toRuleFailure(res, 'The stocking standard could not be opened.');
}

async function post(
  openingId: number,
  path: string,
  keyCheck: TombstoneKeyCheck | null,
  openingRevisionCount: number | null,
  fallback: string,
): Promise<Ssu310ActionResult> {
  return json(
    await apiFetch(`${base(openingId)}/${path}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ keyCheck, openingRevisionCount }),
    }),
    fallback,
  );
}

/** Amendment ("Major Amendment"): creates the amendment of an APP opening. */
export function createAmendment(
  openingId: number,
  keyCheck: TombstoneKeyCheck | null,
): Promise<Ssu310ActionResult> {
  return post(openingId, 'amendment', keyCheck, null, 'The amendment could not be created.');
}

/** Submit Amendment: the AMD opening goes to SUB. */
export function submitAmendment(
  openingId: number,
  keyCheck: TombstoneKeyCheck | null,
  openingRevisionCount: number | null,
): Promise<Ssu310ActionResult> {
  return post(
    openingId,
    'submit-amendment',
    keyCheck,
    openingRevisionCount,
    'The amendment could not be submitted.',
  );
}
