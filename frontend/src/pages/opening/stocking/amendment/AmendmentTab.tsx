import type { FC } from 'react';
import { Route, Routes, useSearchParams } from 'react-router-dom';

import { useOpening } from '@/context/opening/useOpening';

import AmendmentPrint from './AmendmentPrint';
import AmendmentScreen from './AmendmentScreen';

const num = (v: string | null): number | null => {
  if (v == null || v.trim() === '' || !/^\d+$/.test(v.trim())) return null;
  return Number(v);
};

/**
 * RESULTS312 inside the Stocking Standards tab, mounted at
 * `/openings/:openingId/stocking-standards/amendment/*`. `?suId=` is the SU
 * RESULTS310 sent (legacy bucket `p_stocking_standard_unit_id`); `print` is
 * the printer-friendly view (`?suId=&layer=`). Back returns to `..`.
 */
const AmendmentTab: FC = () => {
  const { openingId } = useOpening();
  const [params] = useSearchParams();
  if (openingId == null) return null;
  const suId = num(params.get('suId'));
  return (
    <Routes>
      <Route
        index
        element={
          <AmendmentScreen
            key={`${openingId}|${suId ?? ''}`}
            openingId={openingId}
            initialSuId={suId}
          />
        }
      />
      <Route
        path="print"
        element={<AmendmentPrint openingId={openingId} suId={suId} layer={params.get('layer')} />}
      />
    </Routes>
  );
};

export default AmendmentTab;
