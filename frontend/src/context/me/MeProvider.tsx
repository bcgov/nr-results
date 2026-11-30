import { useCallback, useEffect, useMemo, useState, type FC, type ReactNode } from 'react';

import { useAuth } from '@/context/auth/useAuth';
import { useOrg } from '@/context/org/useOrg';
import { getMe } from '@/services/me';

import { MeContext, type Me } from './MeContext';

/**
 * Loads the caller's RESULTS context (roles, legacy user context and the
 * WebADE actions they may perform) once signed in, and again whenever the
 * active org changes, because a client-scoped user's grants depend on it.
 */
export const MeProvider: FC<{ children: ReactNode }> = ({ children }) => {
  const { isLoggedIn } = useAuth();
  const { activeOrgClientNumber } = useOrg();
  const [me, setMe] = useState<Me | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [nonce, setNonce] = useState(0);

  useEffect(() => {
    if (!isLoggedIn) {
      setMe(null);
      return;
    }
    let cancelled = false;
    setIsLoading(true);
    setError(null);
    getMe()
      .then((m) => {
        if (!cancelled) setMe(m);
      })
      .catch((e: unknown) => {
        if (!cancelled) setError(e instanceof Error ? e.message : 'Unable to load your profile.');
      })
      .finally(() => {
        if (!cancelled) setIsLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [isLoggedIn, activeOrgClientNumber, nonce]);

  const actions = useMemo(() => new Set(me?.actions ?? []), [me]);
  const can = useCallback((action: string) => actions.has(action), [actions]);
  const reload = useCallback(() => setNonce((n) => n + 1), []);

  const value = useMemo(
    () => ({ me, isLoading, error, can, reload }),
    [me, isLoading, error, can, reload],
  );
  return <MeContext.Provider value={value}>{children}</MeContext.Provider>;
};

export default MeProvider;
