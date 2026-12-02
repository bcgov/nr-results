import type { FC } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';

import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';

import AnnualSilvScreen from './AnnualSilvScreen';

/** RESULTS341 Annual Silviculture Accomplishments, mounted at `/submission/annual-silviculture/*`. */
const AnnualSilvRoutes: FC = () => (
  <UnsavedChangesProvider>
    <Routes>
      <Route index element={<AnnualSilvScreen />} />
      <Route path="*" element={<Navigate to="." replace />} />
    </Routes>
  </UnsavedChangesProvider>
);

export default AnnualSilvRoutes;
