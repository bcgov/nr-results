import { useCallback, useEffect, useMemo, useState, type FC, type ReactNode } from 'react';

import type { Me } from '@/context/me/MeContext';
import { useMe } from '@/context/me/useMe';
import type { OpeningTab } from '@/routes/openingTabs';
import {
  EMPTY_KEYS,
  getTombstone,
  keysDiffer,
  searchTombstone,
  type Tombstone,
  type TombstoneKeys,
} from '@/services/openingTombstone';

import {
  OpeningContext,
  type OpeningContextShape,
  type OpeningHeaderNotice,
  type OpeningHeaderSave,
} from './OpeningContext';

/**
 * Legacy setDefaultValues (fresh screen and Clear): a licensee's client is
 * their own; a ministry user below HQ gets their org unit.
 */
export function defaultCriteria(me: Me | null): TombstoneKeys {
  if (!me) return EMPTY_KEYS;
  if (!me.ministry) return { ...EMPTY_KEYS, clientNumber: me.clientNumber };
  if (me.orgLevel.toUpperCase() !== 'H' && me.orgUnitNo !== null) {
    return { ...EMPTY_KEYS, orgUnitNo: String(me.orgUnitNo) };
  }
  return EMPTY_KEYS;
}

/**
 * Holds the current opening for the shell. With an id it loads the
 * tombstone by id (legacy auto-fill), unless `initial` is that opening's
 * tombstone already (e.g. the result of a Go, passed in navigation state, so
 * a licensee/client search keeps showing what it matched as legacy did).
 */
const OpeningProvider: FC<{
  openingId: string | undefined;
  tab: OpeningTab | undefined;
  initial?: Tombstone | null;
  children: ReactNode;
}> = ({ openingId, tab, initial, children }) => {
  const { me, can } = useMe();
  const [tombstone, setTombstone] = useState<Tombstone | null>(
    initial && initial.keys.openingId === openingId ? initial : null,
  );
  const [criteria, setCriteria] = useState<TombstoneKeys>(
    initial && initial.keys.openingId === openingId ? initial.keys : defaultCriteria(me),
  );
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);
  const [headerSave, setHeaderSave] = useState<OpeningHeaderSave | null>(null);
  const [headerNotice, setHeaderNotice] = useState<OpeningHeaderNotice | null>(null);

  const clearHeaderNotice = useCallback(() => {
    setHeaderNotice(null);
  }, []);

  const load = useCallback(async (id: string) => {
    setLoading(true);
    setFailure(null);
    try {
      const t = await getTombstone(id);
      setTombstone(t);
      setCriteria(t.keys);
    } catch (e) {
      setTombstone(null);
      setFailure(e instanceof Error ? e : new Error('The opening could not be loaded.'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    setHeaderNotice(null);
    setHeaderSave(null);
    if (!openingId) return;
    if (tombstone?.keys.openingId === openingId) return;
    void load(openingId);
    // Reload only when the URL's opening changes (a Go result is already current).
  }, [openingId]);

  const reload = useCallback(async () => {
    if (openingId) await load(openingId);
  }, [openingId, load]);

  const search = useCallback(
    async (typed: TombstoneKeys) => {
      setLoading(true);
      setFailure(null);
      try {
        const t = await searchTombstone(typed, tombstone ? tombstone.keys : null);
        setHeaderNotice(null);
        setTombstone(t);
        setCriteria(t.keys);
        return t;
      } catch (e) {
        const err = e instanceof Error ? e : new Error('The opening could not be found.');
        setFailure(err);
        throw err;
      } finally {
        setLoading(false);
      }
    },
    [tombstone],
  );

  const clear = useCallback(() => {
    setTombstone(null);
    setFailure(null);
    setHeaderNotice(null);
    setHeaderSave(null);
    setCriteria(defaultCriteria(me));
  }, [me]);

  const value = useMemo<OpeningContextShape>(() => {
    const editEnabled = !!tombstone?.editEnabled;
    return {
      // Legacy openings can have negative IDs (e.g. -282120000).
      openingId: openingId && /^-?\d+$/.test(openingId) ? Number(openingId) : null,
      tombstone,
      loading,
      failure,
      tab,
      criteria,
      setCriteria,
      criteriaDirty: !!tombstone && keysDiffer(tombstone.keys, criteria),
      editEnabled,
      canUpdate: !!tombstone?.canUpdate,
      revisionCount: tombstone?.openingRevisionCount ?? null,
      saveEnabled: (action: string) => can(action) && editEnabled,
      keyCheck: () =>
        tombstone
          ? {
              openingId: Number(tombstone.keys.openingId),
              loaded: tombstone.keys,
              current: criteria,
            }
          : null,
      reload,
      search,
      clear,
      headerSave,
      setHeaderSave,
      headerNotice,
      setHeaderNotice,
      clearHeaderNotice,
    };
  }, [
    openingId,
    tombstone,
    loading,
    failure,
    tab,
    criteria,
    can,
    reload,
    search,
    clear,
    headerSave,
    headerNotice,
    clearHeaderNotice,
  ]);

  return <OpeningContext.Provider value={value}>{children}</OpeningContext.Provider>;
};

export default OpeningProvider;
