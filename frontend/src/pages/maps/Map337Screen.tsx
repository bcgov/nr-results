import type { FC } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { openingPath } from '@/routes/openingTabs';

import MapScreen, { useMapView } from './MapScreen';
import { getActivityMap } from './mapsApi';
import { useBack } from './useBack';

/** RESULTS337 Activity Map (map only, no table). Back returns to 315 / 317. */
const Map337Screen: FC = () => {
  const { openingId = '', atuId = '' } = useParams();
  const id = Number(openingId);
  const navigate = useNavigate();
  const back = useBack(() => navigate(openingPath(id, 'activities')));
  const state = useMapView(() => getActivityMap(id, Number(atuId)), `${openingId}|${atuId}`);
  return <MapScreen state={state} title="Activity Map" onBack={back} activity />;
};

export default Map337Screen;
