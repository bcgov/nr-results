import type { FC } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';

import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';

import './amalgamationRequest.scss';
import AmalgamationRequestScreen from './AmalgamationRequestScreen';

/** RESULTS345 Opening Amalgamation, mounted at `/submission/amalgamation/*` (`?openingId=` loads an opening). */
const AmalgamationRequestRoutes: FC = () => (
  <UnsavedChangesProvider>
    <Routes>
      <Route index element={<AmalgamationRequestScreen />} />
      <Route path="*" element={<Navigate to="." replace />} />
    </Routes>
  </UnsavedChangesProvider>
);

export default AmalgamationRequestRoutes;
