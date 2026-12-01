import type { FC } from 'react';
import { Route, Routes } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';

import Map335Screen from './Map335Screen';
import Map336Screen from './Map336Screen';
import Map337Screen from './Map337Screen';
import Map342Screen from './Map342Screen';

/**
 * RESULTS335 / 336 / 337 / 342 as live web maps (/maps/*; USER DECISION Q12). Each path is gated
 * by its legacy entry action in routes/access.ts; the API checks the same actions.
 */
const MapRoutes: FC = () => (
  <Routes>
    <Route path="site-plan/:openingId" element={<Map335Screen />} />
    <Route path="forest-cover/:openingId" element={<Map336Screen />} />
    <Route path="activity/:openingId/:atuId" element={<Map337Screen />} />
    <Route path="overlay/:openingId" element={<Map342Screen />} />
    <Route path="*" element={<NoRecords body="There is no map at this address." />} />
  </Routes>
);

export default MapRoutes;
