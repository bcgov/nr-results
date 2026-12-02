import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { Tombstone, TombstoneKeys } from '@/services/openingTombstone';

/** Backend opening.amalgamation.request.Amg345Views (RESULTS345). */
export interface AmgOpening {
  openingId: number;
  orgUnitNo: number | null;
  openingStatusCode: string | null;
  grossArea: string | null;
  actHarvStartDt: string | null;
  phDeclaredDt: string | null;
  rgDeclaredDt: string | null;
  fgDeclaredDt: string | null;
}

export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

export interface Candidate {
  tombstone: Tombstone;
  opening: AmgOpening;
  messages: UiMessage[];
}

export interface SubmitResult {
  newOpeningId: number;
  amalgamationId: number;
  messages: UiMessage[];
}

const BASE = '/v1/results/amalgamation-requests';

async function send<T>(path: string, method: string, body: unknown, fallback: string): Promise<T> {
  const res = await apiFetch(`${BASE}${path}`, {
    method,
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

/** Go: the tombstone search and the opening's amalgamation row. */
export const searchCandidate = (criteria: TombstoneKeys, current: TombstoneKeys | null) =>
  send<Candidate>(
    '/tombstone-search',
    'POST',
    { criteria, current },
    'The opening could not be found.',
  );

/** Entry with an opening id. */
export const getCandidate = (openingId: number) =>
  send<Candidate>(`/openings/${openingId}`, 'GET', undefined, 'The opening could not be loaded.');

interface Selection {
  openingId: number;
  primaryOpeningId: number | null;
  openingIds: number[];
}

/** Select as Primary (server re-checks status, district and duplicates). */
export const selectPrimary = (s: Selection) =>
  send<AmgOpening>('/select-primary', 'POST', s, 'The opening could not be selected.');

/** Add to Amalgamation List. */
export const addToList = (s: Selection) =>
  send<AmgOpening>('/add-to-list', 'POST', s, 'The opening could not be added.');

/** Submit Amalgamation (legacy SAVE): primary first, then the list. */
export const submitAmalgamation = (primaryOpeningId: number, openingIds: number[]) =>
  send<SubmitResult>(
    '',
    'POST',
    { primaryOpeningId, openingIds },
    'The amalgamation could not be submitted.',
  );
