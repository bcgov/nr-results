import { useEffect, useState } from 'react';

import { getCodeList, type CodeEntry } from '@/services/codeLists';

/** Loads a legacy code list for a dropdown. `filter` is the legacy filter argument, if any. */
export function useCodeList(lookupCode: string, filter?: string) {
  const [state, setState] = useState<{
    entries: CodeEntry[];
    loading: boolean;
    error: string | null;
  }>({ entries: [], loading: true, error: null });

  useEffect(() => {
    let cancelled = false;
    getCodeList(lookupCode, filter)
      .then((entries) => {
        if (!cancelled) setState({ entries, loading: false, error: null });
      })
      .catch((e: unknown) => {
        if (!cancelled)
          setState({
            entries: [],
            loading: false,
            error: e instanceof Error ? e.message : 'Unable to load list.',
          });
      });
    return () => {
      cancelled = true;
    };
  }, [lookupCode, filter]);

  return state;
}
