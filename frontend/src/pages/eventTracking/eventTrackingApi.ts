import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** Legacy p_event_tracking_type: O = opening, S = standards regime. */
export type EventTrackingType = 'O' | 'S';

/** Whose history: an opening or a standards regime. */
export type EventOwner = { type: 'O'; openingId: number } | { type: 'S'; standardsId: number };

/** RESULTS610 / 615 type O header (backend Evt610OpeningHeader); '' for NULL. */
export interface EventOpeningHeader {
  openingId: string;
  cuttingPermitId: string;
  timberMark: string;
  cutBlockId: string;
  forestFileId: string;
  clientNumber: string;
  location: string;
  clientName: string;
}

/** RESULTS610 / 615 type S header (backend Evt610StandardsHeader). */
export interface EventStandardsHeader {
  standardsId: string;
  standardsName: string;
  objective: string;
}

/** One RESULTS610 row (backend Evt610Row). */
export interface EventHistoryRow {
  amendmentNumber: string;
  eventDateTime: string;
  userName: string;
  event: string;
  /** The first 50 characters when `descriptionTruncated`, else the whole description. */
  description: string;
  descriptionTruncated: boolean;
  xmlFileName: string;
  emailSentInd: string;
  sentTo: string;
  auditEventId: number | null;
  stockingEventHistoryId: number | null;
}

/** RESULTS610 (backend Evt610History). */
export interface EventHistory {
  type: EventTrackingType;
  opening: EventOpeningHeader | null;
  standards: EventStandardsHeader | null;
  rows: EventHistoryRow[];
}

/** One RESULTS615 audit detail row (backend Evt615Detail.Row). */
export interface EventDetailRow {
  tableName: string;
  columnName: string;
  /** The legacy column label (results.column.TABLE.COLUMN), else the raw column name. */
  columnLabel: string;
  businessIdentifier: string;
  oldValue: string;
  newValue: string;
  entryTimestamp: string;
  entryUserid: string;
}

/** RESULTS615 (backend Evt615Detail). */
export interface EventDetail {
  type: EventTrackingType;
  opening: EventOpeningHeader | null;
  standards: EventStandardsHeader | null;
  eventDate: string;
  event: string;
  amendmentNumber: string;
  rows: EventDetailRow[];
}

// apiFetch prepends VITE_API_BASE_URL (e.g. "/api"), so paths start at /v1.
const base = (owner: EventOwner) =>
  owner.type === 'O'
    ? `/v1/results/event-tracking/openings/${encodeURIComponent(owner.openingId)}/events`
    : `/v1/results/event-tracking/standards/${encodeURIComponent(owner.standardsId)}/events`;

/** RESULTS610 GET. */
export async function getEventHistory(owner: EventOwner): Promise<EventHistory> {
  const res = await apiFetch(base(owner));
  if (!res.ok) throw await toRuleFailure(res, 'The event history could not be loaded.');
  return (await res.json()) as EventHistory;
}

/** RESULTS610 Event Description popup: the full description of one row. */
export async function getEventDescription(
  owner: EventOwner,
  row: Pick<EventHistoryRow, 'auditEventId' | 'stockingEventHistoryId'>,
): Promise<string> {
  const q =
    row.auditEventId != null
      ? `auditEventId=${encodeURIComponent(row.auditEventId)}`
      : `stockingEventHistoryId=${encodeURIComponent(row.stockingEventHistoryId ?? '')}`;
  const res = await apiFetch(`${base(owner)}/description?${q}`);
  if (!res.ok) throw await toRuleFailure(res, 'The event description could not be loaded.');
  return ((await res.json()) as { description: string }).description;
}

/** RESULTS615 GET. */
export async function getEventDetail(owner: EventOwner, eventId: number): Promise<EventDetail> {
  const res = await apiFetch(`${base(owner)}/${encodeURIComponent(eventId)}`);
  if (!res.ok) throw await toRuleFailure(res, 'The event details could not be loaded.');
  return (await res.json()) as EventDetail;
}

const num = (s: string | null) => (s && /^\d+$/.test(s) ? Number(s) : null);
const signedNum = (s: string | null) => (s && /^-?\d+$/.test(s) ? Number(s) : null);

/**
 * The owner named by the query: `type=O&openingId=`, or `type=S&standardsId=` (RESULTS501 sends
 * `standardsRegimeId`, accepted too). Null when the query names none.
 */
export function ownerFromQuery(params: URLSearchParams): EventOwner | null {
  const type = params.get('type');
  if (type === 'O') {
    const openingId = signedNum(params.get('openingId'));
    return openingId == null ? null : { type: 'O', openingId };
  }
  if (type === 'S') {
    const standardsId = num(params.get('standardsId') ?? params.get('standardsRegimeId'));
    return standardsId == null ? null : { type: 'S', standardsId };
  }
  return null;
}

/** The query naming the owner, as RESULTS610 reads it. */
export const ownerQuery = (owner: EventOwner) =>
  owner.type === 'O'
    ? `type=O&openingId=${owner.openingId}`
    : `type=S&standardsId=${owner.standardsId}`;

/** RESULTS610 for the owner. */
export const historyPath = (owner: EventOwner) => `/event-tracking/history?${ownerQuery(owner)}`;

/** RESULTS615 for one audit event of the owner. */
export const detailPath = (owner: EventOwner, eventId: number) =>
  `/event-tracking/history/details?${ownerQuery(owner)}&eventId=${eventId}`;
