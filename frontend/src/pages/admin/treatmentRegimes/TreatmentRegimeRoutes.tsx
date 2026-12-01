import type { FC, ReactNode } from 'react';
import { Route, Routes } from 'react-router-dom';

import { useMe } from '@/context/me/useMe';
import NotAuthorized from '@/pages/opening/NotAuthorized';

import TreatmentRegimeDetailsScreen from './TreatmentRegimeDetailsScreen';
import TreatmentRegimeListScreen from './TreatmentRegimeListScreen';
import { A530, A531 } from './treatmentRegimeApi';

/** A screen whose WebADE entry action the user lacks (legacy security error). */
const Gate: FC<{ action: string; children: ReactNode }> = ({ action, children }) => {
  const { can } = useMe();
  // The security error goes to the error snackbar (inline only without a provider).
  return can(action) ? children : <NotAuthorized />;
};

/**
 * Admin > Treatment Regimes, mounted at `/admin/treatment-regimes/*`:
 *
 * - index: RESULTS530 Treatment Regime List (`?copyToOpening=<openingId>` from RESULTS315 "Copy Regime")
 * - `:regimeId`: RESULTS531 Treatment Regime Details (copy mode with `?copyToOpening=<openingId>`)
 */
const TreatmentRegimeRoutes: FC = () => (
  <Routes>
    <Route
      index
      element={
        <Gate action={A530}>
          <TreatmentRegimeListScreen />
        </Gate>
      }
    />
    <Route
      path=":regimeId"
      element={
        <Gate action={A531}>
          <TreatmentRegimeDetailsScreen />
        </Gate>
      }
    />
  </Routes>
);

export default TreatmentRegimeRoutes;
