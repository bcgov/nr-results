import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';

/** A screen message legacy showed on success (backend struct.v1.UiMessage). */
export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

/** One page of a legacy search (backend struct.v1.PagedResult), 50 rows per page. */
export interface PagedResult<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  messages: UiMessage[];
}

/** POSTs search criteria to a search endpoint; throws ApiRuleFailure with legacy messages on 4xx. */
export async function postSearch<C, T>(
  path: string,
  criteria: C,
  page: number,
): Promise<PagedResult<T>> {
  const res = await apiFetch(`${path}?page=${page}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(criteria),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The search could not be completed.');
  return (await res.json()) as PagedResult<T>;
}
