import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** RESULTS201 criteria (backend Inbox201SearchRequest). */
export interface InboxCriteria {
  orgUnitNo: string;
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
  openingId: string;
  licenseeOpeningId: string;
  clientNumber: string;
  clientLocnCode: string;
  licenceNo: string;
  cuttingPermitId: string;
  timberMark: string;
  cutBlockId: string;
  statusCode: string;
  xmlFileName: string;
  standardsId: string;
  sortBy: 'T' | 'S';
  preapproved: boolean;
}

export const EMPTY_CRITERIA: InboxCriteria = {
  orgUnitNo: '',
  openingNumber1: '',
  openingNumber2: '',
  openingNumber3: '',
  openingNumber4: '',
  openingId: '',
  licenseeOpeningId: '',
  clientNumber: '',
  clientLocnCode: '',
  licenceNo: '',
  cuttingPermitId: '',
  timberMark: '',
  cutBlockId: '',
  statusCode: '',
  xmlFileName: '',
  standardsId: '',
  sortBy: 'T',
  preapproved: false,
};

export interface InboxRowActions {
  submitVisible: boolean;
  submitEnabled: boolean;
  acceptVisible: boolean;
  acceptEnabled: boolean;
  approveVisible: boolean;
  approveEnabled: boolean;
  preApproveVisible: boolean;
  preApproveEnabled: boolean;
  notApproveVisible: boolean;
  notApproveEnabled: boolean;
  deleteVisible: boolean;
  deleteEnabled: boolean;
  approveCheckboxVisible: boolean;
  approveCheckboxEnabled: boolean;
  detailsEnabled: boolean;
  historyEnabled: boolean;
}

export type InboxType = 'Opening' | 'Amendment' | 'Amalgamate' | 'Relief' | 'Standards';

/** One result row (backend Inbox201Row). */
export interface InboxRow {
  adminDistrictNo: string | null;
  inboxType: InboxType;
  clientDesc: string;
  openingId: number | null;
  amendmentNumber: number | null;
  reliefApplicationId: number | null;
  amalgamationId: number | null;
  ripId: string;
  previewCommentInd: string | null;
  licence: string;
  cp: string;
  tm: string;
  cb: string;
  status: string;
  submit: string;
  standardsId: string;
  multiSsuInd: string;
  openingNumber: string;
  submittedByUserid: string;
  opRevisionCount: number | null;
  actions: InboxRowActions;
}

export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

export interface InboxSearchResult {
  rows: InboxRow[];
  bulkApproveVisible: boolean;
  approveSelectedEnabled: boolean;
  clientName: string;
  messages: UiMessage[];
}

export interface InboxDefaults {
  orgUnitNo: string;
  clientNumber: string;
  clientName: string;
  sortBy: 'T' | 'S';
  clientLocked: boolean;
}

/** The row an action applies to (backend Inbox201Item). */
export interface InboxItem {
  inboxType: InboxType;
  openingId: number | null;
  amendmentNumber: number | null;
  standardsId: number | null;
  reliefApplicationId: number | null;
  amalgamationId: number | null;
  opRevisionCount: number | null;
}

export interface InboxActionResult {
  messages: UiMessage[];
  items: { item: InboxItem; approved: boolean; messages: UiMessage[] }[];
}

export const itemOf = (r: InboxRow): InboxItem => ({
  inboxType: r.inboxType,
  openingId: r.openingId,
  amendmentNumber: r.amendmentNumber,
  standardsId: r.standardsId ? Number(r.standardsId) : null,
  reliefApplicationId: r.reliefApplicationId,
  amalgamationId: r.amalgamationId,
  opRevisionCount: r.opRevisionCount,
});

const BASE = '/v1/results/inbox';

async function postJson<T>(path: string, body: unknown, fallback: string): Promise<T> {
  const res = await apiFetch(`${BASE}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

export async function getInboxDefaults(): Promise<InboxDefaults> {
  const res = await apiFetch(`${BASE}/defaults`);
  if (!res.ok) throw await toRuleFailure(res, 'Unable to load the inbox.');
  return (await res.json()) as InboxDefaults;
}

export const searchInbox = (c: InboxCriteria) =>
  postJson<InboxSearchResult>('/search', c, 'The search could not be completed.');

export type InboxAction = 'accept' | 'approve' | 'submit' | 'delete';

export const runInboxAction = (action: InboxAction, item: InboxItem) =>
  postJson<InboxActionResult>(`/${action}`, item, 'The action could not be completed.');

export const rejectInboxItem = (item: InboxItem, rejectReason: string) =>
  postJson<InboxActionResult>(
    '/reject',
    { item, rejectReason },
    'Not Approve could not be completed.',
  );

export const preApproveInboxItem = (item: InboxItem, previewerComment: string) =>
  postJson<InboxActionResult>(
    '/pre-approve',
    { item, previewerComment },
    'Pre-Approve could not be completed.',
  );

export const approveSelected = (items: InboxItem[]) =>
  postJson<InboxActionResult>(
    '/approve-selected',
    { items },
    'Approve Selected could not be completed.',
  );

/** RESULTS202: the previewer's comment. */
export async function getPreviewComment(ripId: string): Promise<string> {
  const res = await apiFetch(`${BASE}/previews/${encodeURIComponent(ripId)}`);
  if (!res.ok) throw await toRuleFailure(res, 'Unable to load the comment.');
  return ((await res.json()) as { previewerComment: string }).previewerComment;
}
