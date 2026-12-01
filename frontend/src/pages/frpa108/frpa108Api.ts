import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { Tombstone, TombstoneKeyCheck, TombstoneKeys } from '@/services/openingTombstone';

/** Backend opening.relief.Frpa108Views (RESULTS108 FRPA s.108 Application). Texts are legacy's ('' = NULL). */
export interface Option {
  code: string;
  description: string;
}

export interface Disturbance {
  activityTreatmentUnitId: number;
  baseCode: string;
  techniqueCode: string;
  disturbanceDesc: string;
  systemCode: string;
  variantCode: string;
  phaseCode: string;
  startDate: string;
  completionDate: string;
  area: string;
  mapImageId: number | null;
}

export interface Regime {
  regimeId: number;
  baseCode: string;
  techniqueCode: string;
  methodCode: string;
  fundSourceCode: string;
  base: string;
  technique: string;
  method: string;
  fundSource: string;
  treatmentAmount: string;
  plannedTreatmentCost: string;
  activityLicenseeId: string;
  revisionCount: number;
  updateTimestamp: string;
}

export interface Attachment {
  attachmentId: number;
  name: string;
  description: string;
  mimeTypeCode: string;
  fileSizeKb: string;
  updateUserid: string;
  revisionCount: number;
}

export interface Application {
  applicationId: number;
  applicationNo: number;
  statusCode: string;
  statusDesc: string;
  disturbance: Disturbance;
  preEventForestCoverDate: string;
  postEventForestCoverDate: string;
  amendmentOpeningId: number | null;
  openingAmendmentNumber: number | null;
  obligationReliefInd: string;
  obligationMetInd: string;
  causeDamageInd: string;
  officiallyInducedErrorInd: string;
  dueDiligenceInd: string;
  authorizationCheckedInd: string;
  submittedDate: string;
  submittedByUserid: string;
  approvedDate: string;
  approvedByUserid: string;
  rejectComment: string;
  revisionCount: number;
  regimes: Regime[];
  attachments: Attachment[];
}

export interface AmendedSu {
  standardsUnitId: string;
  stockingStandardUnitId: number;
  amendUpdatedInd: string;
}

export interface PreApproval {
  previewId: number;
  previewerUserid: string;
  datePreviewed: string;
  comment: string;
}

/** Legacy Results108FRPAAppForm button rules, computed by the server for the caller. */
export interface Buttons {
  /** Role and opening security alone (Save after Add New). */
  maintain: boolean;
  save: boolean;
  submit: boolean;
  saveActivity: boolean;
  approve: boolean;
  notApprove: boolean;
  preApproveVisible: boolean;
}

export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

export interface Frpa108View {
  tombstone: Tombstone;
  application: Application | null;
  numberOfApps: number;
  selectedRecord: number | null;
  amendmentOpeningId: number | null;
  amendmentNumber: number | null;
  disturbances: Option[];
  forestCoverDates: Option[];
  amendedSus: AmendedSu[];
  preApproval: PreApproval | null;
  buttons: Buttons;
  messages: UiMessage[];
}

export interface SaveRequest {
  applicationId: number | null;
  revisionCount: number | null;
  disAtuId: string;
  preEventForestCoverDate: string;
  postEventForestCoverDate: string;
  obligationReliefInd: string;
  obligationMetInd: string;
  causeDamageInd: string;
  officiallyInducedErrorInd: string;
  dueDiligenceInd: string;
  authorizationCheckedInd: string;
  keyCheck: TombstoneKeyCheck | null;
}

export interface RegimeRequest {
  regimeId: number | null;
  regimeRevisionCount: number | null;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvFundSourceCode: string;
  treatmentAmount: string;
  fundingCost: string;
  activityLicenseeId: string;
  keyCheck: TombstoneKeyCheck | null;
}

const BASE = '/v1/results/frpa-108';
const opening = (openingId: number) => `${BASE}/openings/${encodeURIComponent(String(openingId))}`;
const app = (openingId: number, applicationId: number) =>
  `${opening(openingId)}/applications/${encodeURIComponent(String(applicationId))}`;

async function send<T>(path: string, method: string, body: unknown, fallback: string): Promise<T> {
  const res = await apiFetch(path, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body ?? {}),
  });
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

/** RESULTS108 tombstone Go. */
export async function searchOpening(
  criteria: TombstoneKeys,
  current: TombstoneKeys | null,
): Promise<Tombstone> {
  return send(
    `${BASE}/tombstone-search`,
    'POST',
    { criteria, current },
    'The opening could not be found.',
  );
}

/** GET: by application id (inbox Details), by position (`record`, paging) or the latest. */
export async function getFrpa108(
  openingId: number,
  params: { applicationId?: number | null; record?: number | null } = {},
): Promise<Frpa108View> {
  const q = new URLSearchParams();
  if (params.applicationId != null) q.set('applicationId', String(params.applicationId));
  if (params.record != null) q.set('record', String(params.record));
  const qs = q.toString();
  const res = await apiFetch(`${opening(openingId)}${qs ? `?${qs}` : ''}`);
  if (!res.ok) throw await toRuleFailure(res, 'The FRPA application could not be loaded.');
  return (await res.json()) as Frpa108View;
}

/** Select Disturbance (GET DISTURBANCE). */
export async function getDisturbance(openingId: number, atuId: string): Promise<Disturbance> {
  const res = await apiFetch(`${opening(openingId)}/disturbances/${encodeURIComponent(atuId)}`);
  if (!res.ok) throw await toRuleFailure(res, 'The disturbance could not be loaded.');
  return (await res.json()) as Disturbance;
}

export const saveApplication = (openingId: number, req: SaveRequest) =>
  send<Frpa108View>(
    `${opening(openingId)}/applications`,
    'POST',
    req,
    'The application could not be saved.',
  );

export const submitApplication = (openingId: number, req: SaveRequest) =>
  send<Frpa108View>(
    `${opening(openingId)}/applications/submit`,
    'POST',
    req,
    'The application could not be submitted.',
  );

export const deleteApplication = (
  openingId: number,
  applicationId: number,
  revisionCount: number,
  keyCheck: TombstoneKeyCheck | null,
) =>
  send<Frpa108View>(
    app(openingId, applicationId),
    'DELETE',
    { revisionCount, keyCheck },
    'The application could not be deleted.',
  );

export const saveRegime = (openingId: number, applicationId: number, req: RegimeRequest) =>
  send<Frpa108View>(
    `${app(openingId, applicationId)}/regimes`,
    'POST',
    req,
    'The activity could not be saved.',
  );

export const deleteRegime = (
  openingId: number,
  applicationId: number,
  regime: Regime,
  keyCheck: TombstoneKeyCheck | null,
) =>
  send<Frpa108View>(
    `${app(openingId, applicationId)}/regimes/${regime.regimeId}`,
    'DELETE',
    { revisionCount: regime.revisionCount, keyCheck },
    'The activity could not be deleted.',
  );

export const approveApplication = (
  openingId: number,
  applicationId: number,
  revisionCount: number,
  keyCheck: TombstoneKeyCheck | null,
) =>
  send<Frpa108View>(
    `${app(openingId, applicationId)}/approve`,
    'POST',
    { revisionCount, keyCheck },
    'The application could not be approved.',
  );

export const notApproveApplication = (
  openingId: number,
  applicationId: number,
  revisionCount: number,
  rejectComment: string,
) =>
  send<Frpa108View>(
    `${app(openingId, applicationId)}/not-approve`,
    'POST',
    { revisionCount, rejectComment },
    'The application could not be rejected.',
  );

export const preApproveApplication = (openingId: number, applicationId: number, comment: string) =>
  send<Frpa108View>(
    `${app(openingId, applicationId)}/pre-approve`,
    'POST',
    { comment },
    'The application could not be pre-approved.',
  );

/** Save Attachment: new (`attachment` null, file required) or an update (file optional). */
export async function saveAttachment(
  openingId: number,
  applicationId: number,
  attachment: Attachment | null,
  description: string,
  file: File | null,
  keyCheck: TombstoneKeyCheck | null,
): Promise<Frpa108View> {
  const form = new FormData();
  form.append(
    'request',
    new Blob(
      [JSON.stringify({ description, revisionCount: attachment?.revisionCount ?? null, keyCheck })],
      { type: 'application/json' },
    ),
  );
  if (file) form.append('file', file, file.name);
  const base = `${app(openingId, applicationId)}/attachments`;
  const res = await apiFetch(attachment ? `${base}/${attachment.attachmentId}` : base, {
    method: 'POST',
    body: form,
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be saved.');
  return (await res.json()) as Frpa108View;
}

export const deleteAttachment = (
  openingId: number,
  applicationId: number,
  attachment: Attachment,
  keyCheck: TombstoneKeyCheck | null,
) =>
  send<Frpa108View>(
    `${app(openingId, applicationId)}/attachments/${attachment.attachmentId}`,
    'DELETE',
    { revisionCount: attachment.revisionCount, keyCheck },
    'The attachment could not be deleted.',
  );

/** View: the attachment as a blob (downloaded under its name, as legacy's Content-Disposition: attachment). */
export async function fetchAttachment(
  openingId: number,
  applicationId: number,
  attachmentId: number,
): Promise<Blob> {
  const res = await apiFetch(
    `${app(openingId, applicationId)}/attachments/${attachmentId}/content`,
    { headers: { Accept: '*/*' } },
  );
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be opened.');
  return res.blob();
}
