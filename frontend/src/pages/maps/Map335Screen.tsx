import type { FC } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { openingPath } from '@/routes/openingTabs';

import MapScreen, { useMapView } from './MapScreen';
import { getSitePlanMap, type Map335Unit } from './mapsApi';
import { useBack } from './useBack';

/**
 * results335Spmap.jsp: more than 6 SUs list vertically (one row per SU, Total last); otherwise
 * the table is transposed (one column per SU, a Total column last).
 */
export const UnitsTable: FC<{ units: Map335Unit[]; totalNar: string }> = ({ units, totalNar }) =>
  units.length > 6 ? (
    <div className="results-map__table-wrap">
      <table className="results-map__table">
        <thead>
          <tr>
            <th scope="col">Standard Unit</th>
            <th scope="col" className="results-map__numeric">
              Net Area
            </th>
            <th scope="col">BGC Zone</th>
          </tr>
        </thead>
        <tbody>
          {units.map((u) => (
            <tr key={u.standardsUnitId}>
              <td>{u.standardsUnitId}</td>
              <td className="results-map__numeric">{u.netArea}</td>
              <td>{u.bgcZoneCode}</td>
            </tr>
          ))}
          <tr>
            <th scope="row">Total:</th>
            <td className="results-map__numeric">{totalNar}</td>
            <td />
          </tr>
        </tbody>
      </table>
    </div>
  ) : (
    <div className="results-map__table-wrap">
      <table className="results-map__table">
        <tbody>
          <tr>
            <th scope="row">Standard Unit</th>
            {units.map((u) => (
              <td key={u.standardsUnitId}>{u.standardsUnitId}</td>
            ))}
            <th scope="col">Total</th>
          </tr>
          <tr>
            <th scope="row">Net Area</th>
            {units.map((u) => (
              <td key={u.standardsUnitId} className="results-map__numeric">
                {u.netArea}
              </td>
            ))}
            <td className="results-map__numeric">{totalNar}</td>
          </tr>
          <tr>
            <th scope="row">BGC Zone</th>
            {units.map((u) => (
              <td key={u.standardsUnitId}>{u.bgcZoneCode}</td>
            ))}
            <td />
          </tr>
        </tbody>
      </table>
    </div>
  );

/** RESULTS335 Site Plan Map. Back returns to the screen the SP Map button was pressed on. */
const Map335Screen: FC = () => {
  const { openingId = '' } = useParams();
  const id = Number(openingId);
  const navigate = useNavigate();
  const back = useBack(() => navigate(openingPath(id)));
  const state = useMapView(() => getSitePlanMap(id), openingId);
  return (
    <MapScreen state={state} title="Site Plan Map" onBack={back}>
      {(v) => <UnitsTable units={v.standardsUnits} totalNar={v.totalNar} />}
    </MapScreen>
  );
};

export default Map335Screen;
