import type { FC } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { openingPath } from '@/routes/openingTabs';

import MapScreen, { useMapView } from './MapScreen';
import { getOverlayMap } from './mapsApi';
import { useBack } from './useBack';

/** RESULTS342 Site Plan And Forest Cover Overlay (map only). Back returns to 301. */
const Map342Screen: FC = () => {
  const { openingId = '' } = useParams();
  const id = Number(openingId);
  const navigate = useNavigate();
  const back = useBack(() => navigate(openingPath(id)));
  const state = useMapView(() => getOverlayMap(id), openingId);
  return <MapScreen state={state} title="Site Plan And Forest Cover Overlay" onBack={back} />;
};

export default Map342Screen;
