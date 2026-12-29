import { useState, type FC } from 'react';
import { Navigate, Route, Routes, useSearchParams } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import { defaultCriteria } from '@/context/opening/OpeningProvider';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import PageLayout from '@/pages/PageLayout';
import type { Tombstone, TombstoneKeys } from '@/services/openingTombstone';

import './frpa108.scss';
import Frpa108Criteria from './Frpa108Criteria';
import Frpa108Screen from './Frpa108Screen';
import { searchOpening } from './frpa108Api';

const num = (s: string | null) => (s && /^\d+$/.test(s) ? Number(s) : null);
// Legacy openings can have negative IDs.
const signedNum = (s: string | null) => (s && /^-?\d+$/.test(s) ? Number(s) : null);

/**
 * The RESULTS108 page: the opening criteria (legacy tombstone; menu pick and the e-mail link
 * `?openingId=`) and, once an opening is chosen, the application. From the inbox Details:
 * `?openingId=<id>&applicationId=<id>` (legacy approve/reject mode: Approve / Pre-Approve / Not Approve,
 * no paging or Add New, Back to the inbox).
 */
const Frpa108Page: FC = () => {
  const { me } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const [params, setParams] = useSearchParams();
  const openingId = signedNum(params.get('openingId'));
  const applicationId = num(params.get('applicationId'));
  const [criteria, setCriteria] = useState<TombstoneKeys>(() => defaultCriteria(me));
  const [tombstone, setTombstone] = useState<Tombstone | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);

  const loaded = (t: Tombstone) => {
    setTombstone(t);
    setCriteria(t.keys);
  };

  const go = (typed: TombstoneKeys) =>
    confirmDiscard(() => {
      setBusy(true);
      setFailure(null);
      searchOpening(typed, tombstone?.keys ?? null)
        .then((t) => {
          loaded(t);
          // Go leaves the inbox's approve/reject mode (legacy cleared p_silv_relief_application_id).
          setParams({ openingId: t.keys.openingId });
        })
        .catch((e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e))))
        .finally(() => setBusy(false));
    });

  const clear = () =>
    confirmDiscard(() => {
      setTombstone(null);
      setFailure(null);
      setCriteria(defaultCriteria(me));
      setParams({});
    });

  return (
    <PageLayout title="FRPA 108 Application">
      <Frpa108Criteria
        criteria={criteria}
        onChange={setCriteria}
        tombstone={openingId != null ? tombstone : null}
        failure={failure}
        busy={busy}
        onGo={go}
        onClear={clear}
      />
      {openingId != null && (
        <Frpa108Screen
          key={`${openingId}|${applicationId ?? ''}`}
          openingId={openingId}
          applicationId={applicationId}
          approveMode={applicationId != null}
          criteria={criteria}
          onTombstone={loaded}
        />
      )}
    </PageLayout>
  );
};

/** RESULTS108 FRPA s.108 application, mounted at `/submission/frpa-108/*`. */
const Frpa108Routes: FC = () => (
  <UnsavedChangesProvider>
    <Routes>
      <Route index element={<Frpa108Page />} />
      <Route path="*" element={<Navigate to="." replace />} />
    </Routes>
  </UnsavedChangesProvider>
);

export default Frpa108Routes;
