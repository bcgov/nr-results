import { useCallback, useEffect, useState } from 'react';

import type { PagedResult } from '@/services/paged';

interface Saved<C, T> {
  criteria: C;
  searched: C | null;
  result: PagedResult<T> | null;
}

/**
 * Criteria, results and paging for a legacy search. Paging re-runs the last
 * searched criteria (legacy's pager did not pick up edited criteria). With a
 * `persistKey` the state survives leaving the screen in this tab, as legacy's
 * session-scoped form did; lookups (modals) pass none and start fresh.
 */
export function usePagedSearch<C, T>(
  empty: C,
  run: (criteria: C, page: number) => Promise<PagedResult<T>>,
  persistKey?: string,
) {
  const saved = (() => {
    if (!persistKey) return null;
    try {
      const raw = sessionStorage.getItem(persistKey);
      return raw ? (JSON.parse(raw) as Saved<C, T>) : null;
    } catch {
      return null;
    }
  })();
  const [criteria, setCriteria] = useState<C>(saved?.criteria ?? empty);
  const [searched, setSearched] = useState<C | null>(saved?.searched ?? null);
  const [result, setResult] = useState<PagedResult<T> | null>(saved?.result ?? null);
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);

  useEffect(() => {
    if (!persistKey) return;
    const state: Saved<C, T> = { criteria, searched, result };
    sessionStorage.setItem(persistKey, JSON.stringify(state));
  }, [persistKey, criteria, searched, result]);

  const execute = useCallback(
    async (c: C, page: number) => {
      setLoading(true);
      setFailure(null);
      try {
        const r = await run(c, page);
        setResult(r);
        setSearched(c);
        return r;
      } catch (e) {
        setFailure(e instanceof Error ? e : new Error('The search could not be completed.'));
        setResult(null);
        return null;
      } finally {
        setLoading(false);
      }
    },
    [run],
  );

  const set = <K extends keyof C>(key: K, value: C[K]) =>
    setCriteria((c) => ({ ...c, [key]: value }));

  return {
    criteria,
    setCriteria,
    set,
    result,
    loading,
    failure,
    search: () => execute(criteria, 0),
    goToPage: (page: number) => (searched ? execute(searched, page) : Promise.resolve(null)),
    clear: (next: C) => {
      setCriteria(next);
      setSearched(null);
      setResult(null);
      setFailure(null);
    },
    hadSavedState: saved !== null,
  };
}
