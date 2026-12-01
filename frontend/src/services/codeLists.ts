import { apiFetch, readErrorMessage } from '@/services/apiFetch';

/** One legacy code-list row (backend codes.CodeEntry). */
export interface CodeEntry {
  code: string;
  description: string;
  /** YYYY-MM-DD, or a legacy placeholder such as 1900-01-01. */
  effectiveDate: string | null;
  expiryDate: string | null;
}

const cache = new Map<string, Promise<CodeEntry[]>>();

/**
 * A legacy code list by its lookup code (e.g. `results.lookup.baseCodes`),
 * optionally with the legacy filter argument. Unfiltered lists are cached for
 * the page's lifetime (the server refreshes every 5 minutes, as legacy did).
 */
export function getCodeList(lookupCode: string, filter?: string): Promise<CodeEntry[]> {
  const key = filter === undefined ? lookupCode : `${lookupCode}?${filter}`;
  const hit = cache.get(key);
  if (hit) return hit;
  const query = filter === undefined ? '' : `?filter=${encodeURIComponent(filter)}`;
  const p = apiFetch(`/v1/results/code-lists/${encodeURIComponent(lookupCode)}${query}`).then(
    async (res) => {
      if (!res.ok) {
        cache.delete(key);
        throw new Error((await readErrorMessage(res)) || `Unable to load ${lookupCode}.`);
      }
      return (await res.json()) as CodeEntry[];
    },
  );
  if (filter === undefined) cache.set(key, p);
  return p;
}

/**
 * Legacy ExtCodeBean.isValid(): `now.after(effective) && now.before(expiry)`.
 * Dates are midnight, so a code is valid from its effective date up to, but
 * not including, its expiry date.
 */
export function isCurrent(entry: CodeEntry, today = localToday()): boolean {
  return (
    (!entry.effectiveDate || entry.effectiveDate <= today) &&
    (!entry.expiryDate || entry.expiryDate > today)
  );
}

/**
 * Legacy ExtCodeBean.getExtCodeDescription(): "*" when the code is not valid
 * today, then "code-description" (the legacy dropdown label).
 */
export function extCodeDescription(entry: CodeEntry, today = localToday()): string {
  return `${isCurrent(entry, today) ? '' : '*'}${entry.code}-${entry.description}`;
}

function localToday(): string {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** Test hook. */
export function clearCodeListCache(): void {
  cache.clear();
}
