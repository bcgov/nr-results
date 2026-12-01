import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { CodeEntry } from '@/services/codeLists';
import type { RegimeClient, RegimeView } from '@/pages/inbox/standards/standardsApi';

/** Legacy WebADE screen actions; buttons are `${SCREEN}/<label>`. */
export const A505 = 'RESULTS505STDSPROPOSALACTION';
export const A205 = 'RESULTS205STDSPROPOSALACTION';

/** Backend Std505Screen.Buttons: legacy StandardsButtonManager, computed and enforced server-side. */
export interface Std505Buttons {
  save: boolean;
  selection: boolean;
  client: boolean;
  layerSpecies: boolean;
  deleteLayer: boolean;
  copyLayers: boolean;
  copy: boolean;
  submit: boolean;
  delete: boolean;
  defaultIndEditable: boolean;
  effectiveDisabled: boolean;
}

/** New-regime defaults (legacy setDefaults). */
export interface Std505Defaults {
  regenObligationInd: string;
  clients: RegimeClient[];
  orgUnitNos: number[];
}

/** Backend Std505Screen. `regime` is null for a new regime. */
export interface Std505Screen {
  regime: RegimeView | null;
  /** RESULTS_SREG_USED_BY_SSU: the SUs using the regime, as text. */
  usedBySsu: string;
  buttons: Std505Buttons;
  orgUnitOptions: CodeEntry[];
  defaults: Std505Defaults | null;
}

export interface Std505Result {
  messages: string[];
  screen: Std505Screen;
}

export interface Std505CopyResult extends Std505Result {
  standardsRegimeId: number;
}

export interface HeaderRequest {
  standardsRegimeName: string;
  mofDefaultStandardInd: string;
  standardsObjective: string;
  regulationCode: string;
  geographicDescription: string;
  effectiveDate: string;
  expiryDate: string;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowingEarlyOffsetYrs: string;
  freeGrowingLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  additionalStandards: string;
  orgUnitNos: number[];
  clientNumbers: string[];
  revisionCount: number | null;
}

export interface LayerRequest {
  targetStocking: string;
  minHorizontalDistance: string;
  minPrefStockingStandard: string;
  minStockingStandard: string;
  residualBasalArea: string;
  minPostSpacing: string;
  maxPostSpacing: string;
  maxConifer: string;
  hghtRelativeToComp: string;
  treeSizeUnitCode: string;
  revisionCount: number | null;
  standardsRevisionCount: number;
}

export interface SpeciesRequest {
  silvTreeSpeciesCodeNew: string;
  silvTreeSpeciesCodeOld: string;
  minHeight: string;
  revisionCount: number | null;
  standardsRevisionCount: number;
}

export interface BgcRequest {
  bgcZoneCode: string;
  bgcSubzoneCode: string;
  bgcVariant: string;
  bgcPhase: string;
  becSiteSeriesCd: string;
  becSiteSeriesPhaseCd: string;
  becSeral: string;
  revisionCount: number | null;
  standardsRevisionCount: number;
}

export interface ChildRevision {
  revisionCount: number;
  standardsRevisionCount: number;
}

/** RESULTS205 entered from RESULTS501 (backend Std205ReviewService). */
export interface Std205ReviewButtons {
  copyEnabled: boolean;
  saveEnabled: boolean;
  editEnabled: boolean;
  addNew: boolean;
}

export interface Std205Review {
  regime: RegimeView;
  buttons: Std205ReviewButtons;
}

export interface Std205ReviewResult {
  messages: string[];
  screen: Std205Review;
}

const BASE = '/v1/results/standards-regimes';
const enc = (v: string | number) => encodeURIComponent(String(v));

async function call<T>(
  path: string,
  fallback: string,
  method: 'GET' | 'POST' | 'PUT' = 'GET',
  body?: unknown,
): Promise<T> {
  const res = await apiFetch(
    path,
    method === 'GET'
      ? {}
      : {
          method,
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(body ?? {}),
        },
  );
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

const editor = (id: number) => `${BASE}/${enc(id)}/editor`;
const layerPath = (id: number, code: string) => `${editor(id)}/layers/${enc(code)}`;

export const getNewRegime = () =>
  call<Std505Screen>(`${BASE}/editor/new`, 'The standards proposal could not be opened.');

export const getRegime = (id: number, layer?: string) =>
  call<Std505Screen>(
    `${editor(id)}${layer ? `?layer=${enc(layer)}` : ''}`,
    'The standards proposal could not be loaded.',
  );

export const saveRegime = (id: number | null, h: HeaderRequest) =>
  id === null
    ? call<Std505Result>(`${BASE}/editor`, 'The standards proposal could not be saved.', 'POST', h)
    : call<Std505Result>(editor(id), 'The standards proposal could not be saved.', 'PUT', h);

export const copyRegime = (id: number) =>
  call<Std505CopyResult>(
    `${editor(id)}/copy`,
    'The standards proposal could not be copied.',
    'POST',
  );

export const submitRegime = (id: number, revisionCount: number) =>
  call<Std505Result>(
    `${editor(id)}/submit`,
    'The standards proposal could not be submitted.',
    'POST',
    { revisionCount },
  );

export const deleteRegime = (id: number, revisionCount: number) =>
  call<Std505Result>(
    `${editor(id)}/delete`,
    'The standards proposal could not be deleted.',
    'POST',
    { revisionCount },
  );

export const saveBgc = (id: number, siteSeriesId: number | null, b: BgcRequest) =>
  siteSeriesId === null
    ? call<Std505Result>(`${editor(id)}/bgc`, 'The BGC could not be saved.', 'POST', b)
    : call<Std505Result>(
        `${editor(id)}/bgc/${enc(siteSeriesId)}`,
        'The BGC could not be saved.',
        'PUT',
        b,
      );

export const deleteBgc = (id: number, siteSeriesId: number, r: ChildRevision) =>
  call<Std505Result>(
    `${editor(id)}/bgc/${enc(siteSeriesId)}/delete`,
    'The BGC could not be deleted.',
    'POST',
    r,
  );

export async function saveAttachment(
  id: number,
  attachId: number | null,
  description: string,
  revisionCount: number | null,
  standardsRevisionCount: number,
  file: File | null,
): Promise<Std505Result> {
  const form = new FormData();
  form.append(
    'request',
    new Blob(
      [
        JSON.stringify({
          attachmentDescription: description,
          revisionCount,
          standardsRevisionCount,
        }),
      ],
      { type: 'application/json' },
    ),
  );
  if (file) form.append('file', file, file.name);
  const base = `${editor(id)}/attachments`;
  const res = await apiFetch(attachId === null ? base : `${base}/${enc(attachId)}`, {
    method: 'POST',
    body: form,
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be saved.');
  return (await res.json()) as Std505Result;
}

export const deleteAttachment = (id: number, attachId: number, r: ChildRevision) =>
  call<Std505Result>(
    `${editor(id)}/attachments/${enc(attachId)}/delete`,
    'The attachment could not be deleted.',
    'POST',
    r,
  );

/** The attachment download (attachment; filename="<name>"). */
export async function downloadAttachment(id: number, attachId: number): Promise<Blob> {
  const res = await apiFetch(`${editor(id)}/attachments/${enc(attachId)}/content`, {
    headers: { Accept: '*/*' },
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be opened.');
  return res.blob();
}

export const saveLayer = (id: number, code: string, l: LayerRequest) =>
  call<Std505Result>(layerPath(id, code), 'The layer could not be saved.', 'PUT', l);

export const deleteLayer = (id: number, code: string, r: ChildRevision) =>
  call<Std505Result>(`${layerPath(id, code)}/delete`, 'The layer could not be deleted.', 'POST', r);

export const convertLayers = (id: number, revisionCount: number) =>
  call<Std505Result>(`${editor(id)}/layers/convert`, 'The layers could not be converted.', 'POST', {
    revisionCount,
  });

export const copyLayers = (id: number, code: string, copyToLayers: string[]) =>
  call<Std505Result>(`${layerPath(id, code)}/copy`, 'The layers could not be copied.', 'POST', {
    copyToLayers,
  });

export const saveSpecies = (id: number, code: string, preferred: boolean, s: SpeciesRequest) =>
  call<Std505Result>(
    `${layerPath(id, code)}/species/${preferred ? 'preferred' : 'acceptable'}`,
    'The species could not be saved.',
    'PUT',
    s,
  );

export const deleteSpecies = (
  id: number,
  code: string,
  preferred: boolean,
  species: string,
  r: ChildRevision,
) =>
  call<Std505Result>(
    `${layerPath(id, code)}/species/${preferred ? 'preferred' : 'acceptable'}/${enc(species)}/delete`,
    'The species could not be deleted.',
    'POST',
    r,
  );

export const getReview = (id: number, layer?: string) =>
  call<Std205Review>(
    `${BASE}/${enc(id)}/review${layer ? `?layer=${enc(layer)}` : ''}`,
    'The standards proposal could not be loaded.',
  );

export const saveReviewDates = (
  id: number,
  d: { effectiveDate: string; expiryDate: string; revisionCount: number },
) =>
  call<Std205ReviewResult>(
    `${BASE}/${enc(id)}/review/dates`,
    'The standards proposal could not be saved.',
    'PUT',
    d,
  );

export const copyFromReview = (id: number) =>
  call<Std505CopyResult>(
    `${BASE}/${enc(id)}/review/copy`,
    'The standards proposal could not be copied.',
    'POST',
  );
