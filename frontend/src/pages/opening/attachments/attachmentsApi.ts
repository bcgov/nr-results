import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** Legacy WebADE actions of RESULTS401 (ACTION_LNK grants). */
export const A401_SAVE = 'RESULTS401ATTACHMENTSACTION/Save';
export const A401_CANCEL = 'RESULTS401ATTACHMENTSACTION/Cancel';
export const A401_UPDATE = 'RESULTS401ATTACHMENTSACTION/Update';
export const A401_DELETE = 'RESULTS401ATTACHMENTSACTION/Delete';
export const A401_VIEW = 'RESULTS401ATTACHMENTSACTION/View';

/** ResultsConstants.MAX_FILE_UPLOAD_SIZE (4 MB). */
export const MAX_FILE_BYTES = 4 * 1024 * 1024;

/** One attachment (backend AttachmentViews.Row). */
export interface AttachmentRow {
  fileId: number;
  description: string;
  fileName: string;
  /** `TO_CHAR(bytes/1024,'999,990.00')`, trimmed. */
  fileSizeKb: string;
  mimeTypeCode: string;
  updateUserid: string;
  revisionCount: number;
}

export interface AttachmentList {
  openingId: number;
  rows: AttachmentRow[];
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/attachments`;

export async function listAttachments(openingId: number): Promise<AttachmentList> {
  const res = await apiFetch(base(openingId));
  if (!res.ok) throw await toRuleFailure(res, 'The attachments could not be loaded.');
  return (await res.json()) as AttachmentList;
}

/**
 * Save: a new attachment (`fileId` null, file required) or an update of one
 * (its revision count; the file is optional and replaces the stored one).
 */
export async function saveAttachment(
  openingId: number,
  fileId: number | null,
  revisionCount: number | null,
  description: string,
  file: File | null,
  keyCheck: TombstoneKeyCheck | null,
): Promise<AttachmentList> {
  const form = new FormData();
  form.append(
    'request',
    new Blob([JSON.stringify({ description, revisionCount, keyCheck })], {
      type: 'application/json',
    }),
  );
  if (file) form.append('file', file, file.name);
  const res = await apiFetch(fileId == null ? base(openingId) : `${base(openingId)}/${fileId}`, {
    method: 'POST',
    body: form,
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be saved.');
  return (await res.json()) as AttachmentList;
}

export async function deleteAttachment(
  openingId: number,
  fileId: number,
  revisionCount: number,
  keyCheck: TombstoneKeyCheck | null,
): Promise<AttachmentList> {
  const res = await apiFetch(`${base(openingId)}/${fileId}`, {
    method: 'DELETE',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ revisionCount, keyCheck }),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be deleted.');
  return (await res.json()) as AttachmentList;
}

/** View: the file as a blob (streamed by the API with Content-Disposition inline). */
export async function fetchAttachment(openingId: number, fileId: number): Promise<Blob> {
  const res = await apiFetch(`${base(openingId)}/${fileId}/content`, {
    headers: { Accept: '*/*' },
  });
  if (!res.ok) throw await toRuleFailure(res, 'The attachment could not be opened.');
  return res.blob();
}

/**
 * Types the browser may show in a new tab. Anything else (HTML, SVG, office
 * files...) is downloaded, so an uploaded page can never run as this site.
 */
export function viewableInline(type: string): boolean {
  const t = type.toLowerCase().split(';')[0].trim();
  return (
    t === 'application/pdf' ||
    t === 'text/plain' ||
    ['image/png', 'image/jpeg', 'image/gif', 'image/bmp', 'image/tiff', 'image/webp'].includes(t)
  );
}
