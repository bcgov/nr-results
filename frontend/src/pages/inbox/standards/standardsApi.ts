import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** Legacy WebADE screen actions; buttons are `${SCREEN}/<label>`. */
export const A205 = 'RESULTS205STDSPROPOSALACTION';
export const A206 = 'RESULTS206STANDARDSACTION';

/** One "FSP ID" link (backend Ssu310FspLink; legacy fspLnkAction.do?fsp_id=X&amd_num=N). */
export interface FspLink {
  fspId: string;
  amendmentNumber: string;
}

/** P_STANDARDS_CURSOR (backend StandardsRegimeView.Header). Text values as legacy returned them. */
export interface RegimeHeader {
  standardsRegimeId: number;
  fspIdList: string;
  standardsRegimeName: string;
  standardsObjective: string;
  regulationCode: string;
  regulationDescription: string;
  geographicDescription: string;
  standardsRegimeStatusCode: string;
  statusDescription: string;
  effectiveDate: string;
  expiryDate: string;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowingEarlyOffsetYrs: string;
  freeGrowingLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  additionalStandards: string;
  rejectNote: string;
  submittedByUserId: string;
  ripId: string;
  mofDefaultStandardInd: string;
  updateUserId: string;
  revisionCount: number;
}

export interface RegimeOrgUnit {
  orgUnitNo: number;
  orgUnitCode: string;
  orgUnitName: string;
}

export interface RegimeClient {
  clientNumber: string;
  clientName: string;
  clientAcronym: string;
}

export interface RegimeAttachment {
  standardsRegimeAttachId: number;
  attachmentName: string;
  attachmentDescription: string;
  mimeTypeCode: string;
  /** KB, e.g. "12.50". */
  fileSize: string;
  revisionCount: number;
}

export interface RegimeBgc {
  standardRegimeSiteSeriesId: number;
  bgcZoneCode: string;
  bgcSubzoneCode: string;
  bgcVariant: string;
  bgcPhase: string;
  becSiteSeriesCd: string;
  becSiteSeriesPhaseCd: string;
  becSeral: string;
}

export interface RegimeLayers {
  singleId: number | null;
  layer1Id: number | null;
  layer2Id: number | null;
  layer3Id: number | null;
  layer4Id: number | null;
}

export interface RegimeLayer {
  standardsRegimeLayerId: number | null;
  stockingLayerCode: string;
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
}

export interface RegimeSpecies {
  silvTreeSpeciesCode: string;
  speciesDescription: string;
  minHeight: string;
  revisionCount: number;
}

/** Backend StandardsRegimeView (shared with RESULTS505). */
export interface RegimeView {
  header: RegimeHeader;
  fspLinks: FspLink[];
  orgUnits: RegimeOrgUnit[];
  clients: RegimeClient[];
  attachments: RegimeAttachment[];
  bgcZones: RegimeBgc[];
  layers: RegimeLayers;
  /** I, 1, 2, 3 or 4. */
  layerSelected: string;
  layer: RegimeLayer;
  preferred: RegimeSpecies[];
  acceptable: RegimeSpecies[];
}

/** Legacy StandardsButtonManager state, computed server-side. */
export interface Std205Buttons {
  approveVisible: boolean;
  approveEnabled: boolean;
  preApproveVisible: boolean;
  notApproveEnabled: boolean;
  datesEditable: boolean;
  rejectNoteEditable: boolean;
}

/** The existing pre-approval (RESULTS_INBOX_PREVIEW). */
export interface PreApproval {
  resultsInboxPreviewId: number;
  previewerUserid: string;
  datePreviewed: string;
  previewerComment: string;
  revisionCount: number;
}

export interface Std205Screen {
  regime: RegimeView;
  buttons: Std205Buttons;
  preApproval: PreApproval | null;
}

export interface Std205Decision {
  effectiveDate: string;
  expiryDate: string;
  rejectNote: string;
  revisionCount: number;
}

export interface Std205Result {
  messages: string[];
  screen: Std205Screen;
}

/** RESULTS206 row: SU and its standards regime id. */
export interface Std206Row {
  standardsUnitId: number;
  standardsRegimeId: number | null;
}

export interface Std206List {
  openingId: number;
  rows: Std206Row[];
  messages: string[];
}

const BASE = '/v1/results/standards-regimes';
const enc = (v: string | number) => encodeURIComponent(String(v));

async function call<T>(path: string, fallback: string, body?: unknown): Promise<T> {
  const res = await apiFetch(
    path,
    body === undefined
      ? {}
      : {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(body),
        },
  );
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

export const getProposal = (regimeId: number, layer?: string) =>
  call<Std205Screen>(
    `${BASE}/${enc(regimeId)}/proposal${layer ? `?layer=${enc(layer)}` : ''}`,
    'The standards proposal could not be loaded.',
  );

export const approveProposal = (regimeId: number, d: Std205Decision) =>
  call<Std205Result>(
    `${BASE}/${enc(regimeId)}/proposal/approve`,
    'The standards proposal could not be approved.',
    d,
  );

export const notApproveProposal = (regimeId: number, d: Std205Decision) =>
  call<Std205Result>(
    `${BASE}/${enc(regimeId)}/proposal/not-approve`,
    'The standards proposal could not be rejected.',
    d,
  );

export const preApproveProposal = (regimeId: number, previewerComment: string) =>
  call<Std205Result>(
    `${BASE}/${enc(regimeId)}/proposal/pre-approve`,
    'The standards proposal could not be pre-approved.',
    { previewerComment },
  );

/** The attachment download (attachment; filename="<name>"). */
export async function downloadAttachment(regimeId: number, attachId: number): Promise<Blob> {
  const res = await apiFetch(`${BASE}/${enc(regimeId)}/attachments/${enc(attachId)}/content`, {
    headers: { Accept: '*/*' },
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be opened.');
  return res.blob();
}

export const getOpeningStandards = (openingId: number) =>
  call<Std206List>(
    `/v1/results/openings/${enc(openingId)}/standards-units/regimes`,
    'The standards could not be loaded.',
  );
