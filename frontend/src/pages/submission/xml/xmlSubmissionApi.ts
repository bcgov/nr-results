import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** XML submission API (backend XmlSubmissionController; docs/xml-submission.md). */

/** Register U1: uploads are capped at 100 MB. */
export const MAX_FILE_BYTES = 100 * 1024 * 1024;

/** SUB / PRO / ACC / PTL / REJ (legacy ESF statuses). */
export type SubmissionStatus = 'SUB' | 'PRO' | 'ACC' | 'PTL' | 'REJ';

export interface SubmissionSummary {
  submissionId: number;
  status: SubmissionStatus;
  /** Legacy ESF text: Submitted, InProgress, Accepted, Partial, Rejected. */
  statusDescription: string;
  validationOnly: boolean;
  submittedBy: string;
  clientNumber: string | null;
  districtCode: string | null;
  fileName: string;
  openingCount: number;
  submittedAt: string | null;
  completedAt: string | null;
  attempts: number;
  nextAttemptAt: string | null;
}

export interface SubmissionList {
  rows: SubmissionSummary[];
  /** The caller sees every submitter's rows (ministry administrator). */
  allUsers: boolean;
}

export interface OutcomeMessage {
  /** GML / VALIDATION / PROCESSING. */
  kind: string;
  /** Legacy text, may carry `%helpURL:page:label%` tokens. */
  text: string;
}

export interface RenderTarget {
  formType: string;
  feature: string;
  position: number;
  label: string;
  action: string | null;
}

export interface OpeningOutcome {
  index: number;
  openingId: number | null;
  openingLabel: string;
  messageKey: string;
  messageText: string;
  accepted: boolean;
  messages: OutcomeMessage[];
  wouldRender: RenderTarget[];
}

export interface SubmissionOutcome {
  submissionId: number;
  status: SubmissionStatus;
  /** Legacy status message: plain text with `\n` and help tokens. */
  statusText: string;
  statusHtml: string;
  fileMessages: string[];
  openings: OpeningOutcome[];
  recoverable: boolean;
  completedAt: string | null;
}

export interface SubmissionDetail {
  summary: SubmissionSummary;
  outcome: SubmissionOutcome | null;
  /** Base for help tokens; '' shows the label only. */
  helpBaseUrl: string;
}

export interface ListFilter {
  status?: SubmissionStatus | '';
  /** ISO instants. */
  from?: string;
  to?: string;
}

const BASE = '/v1/results/xml-submissions';

/** Still being worked on: poll. */
export const isPending = (status: SubmissionStatus): boolean =>
  status === 'SUB' || status === 'PRO';

export async function uploadSubmission(
  file: File,
  validationOnly: boolean,
): Promise<SubmissionSummary> {
  const form = new FormData();
  form.append('file', file, file.name);
  const res = await apiFetch(`${BASE}?validationOnly=${validationOnly ? 'true' : 'false'}`, {
    method: 'POST',
    body: form,
  });
  if (!res.ok) throw await toRuleFailure(res, 'The file could not be submitted.');
  return (await res.json()) as SubmissionSummary;
}

export async function listSubmissions(filter: ListFilter = {}): Promise<SubmissionList> {
  const q = new URLSearchParams();
  if (filter.status) q.set('status', filter.status);
  if (filter.from) q.set('from', filter.from);
  if (filter.to) q.set('to', filter.to);
  const qs = q.toString();
  const res = await apiFetch(qs ? `${BASE}?${qs}` : BASE);
  if (!res.ok) throw await toRuleFailure(res, 'The submissions could not be loaded.');
  return (await res.json()) as SubmissionList;
}

export async function getSubmission(id: number): Promise<SubmissionDetail> {
  const res = await apiFetch(`${BASE}/${encodeURIComponent(String(id))}`);
  if (!res.ok) throw await toRuleFailure(res, 'The submission could not be loaded.');
  return (await res.json()) as SubmissionDetail;
}

/** The original uploaded file. */
export async function downloadSubmissionFile(id: number): Promise<Blob> {
  const res = await apiFetch(`${BASE}/${encodeURIComponent(String(id))}/file`, {
    headers: { Accept: '*/*' },
  });
  if (!res.ok) throw await toRuleFailure(res, 'The file could not be downloaded.');
  return res.blob();
}
