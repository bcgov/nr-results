import {
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
} from '@carbon/react';
import type { FC } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import { openingPath } from '@/routes/openingTabs';

import MapScreen, { useMapView } from './MapScreen';
import { getForestCoverMap, type Map336Row } from './mapsApi';

const COLUMNS: ReadonlyArray<[keyof Map336Row, string, boolean]> = [
  ['standardsUnitId', 'SU', false],
  ['silvPolygonNo', 'Poly #', false],
  ['silvPolygonArea', 'Poly Area', true],
  ['referenceYear', 'Ref Yr.', true],
  ['siteIndex', 'Site Indx', true],
  ['stockingStatusCode', 'Stck. Stats', false],
  ['stockingTypeCode', 'Stk. Type', false],
  ['forestCoverLayerCode', 'Lyr', false],
  ['totalStemsPerHa', 'Dens', true],
  ['totalWellSpacedStemsPerHa', 'TWS', true],
  ['wellSpacedStemsPerHa', 'WS', true],
  ['freeGrowingStemsPerHa', 'FG', true],
  ['treeSpeciesCode', 'Spcs', false],
  ['avgAge', 'Avg Age', true],
  ['avgHeight', 'Avg Ht', true],
  ['treeSpeciesPct', 'Spc %', true],
];

/** results336Map.jsp polygon table (repeated values blanked by the server, as legacy). */
export const PolygonTable: FC<{ rows: Map336Row[] }> = ({ rows }) =>
  rows.length === 0 ? (
    <NoRecords compact body="No forest cover polygons have been recorded for this opening." />
  ) : (
    <div className="results-map__table-wrap">
      <TableContainer>
        <Table size="sm" aria-label="Forest cover polygons">
          <TableHead>
            <TableRow>
              {COLUMNS.map(([k, label, numeric]) => (
                <TableHeader key={k} className={numeric ? 'results-map__numeric' : undefined}>
                  {label}
                </TableHeader>
              ))}
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.map((r, i) => (
              <TableRow key={`${r.forestCoverId}|${i}`}>
                {COLUMNS.map(([k, , numeric]) => (
                  <TableCell key={k} className={numeric ? 'results-map__numeric' : undefined}>
                    {r[k]}
                  </TableCell>
                ))}
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </div>
  );

/**
 * RESULTS336 Forest Cover Map: the current forest cover, or `?landStatusDate=YYYY-MM-DD` for a
 * land status snapshot (329). Back always returns to RESULTS320 (Results336MapAction "Back").
 */
const Map336Screen: FC = () => {
  const { openingId = '' } = useParams();
  const [params] = useSearchParams();
  const landStatusDate = params.get('landStatusDate');
  const id = Number(openingId);
  const navigate = useNavigate();
  const state = useMapView(
    () => getForestCoverMap(id, landStatusDate),
    `${openingId}|${landStatusDate ?? ''}`,
  );
  return (
    <MapScreen
      state={state}
      title="Forest Cover Map"
      onBack={() => navigate(openingPath(id, 'forest-cover'))}
    >
      {(v) => <PolygonTable rows={v.polygons} />}
    </MapScreen>
  );
};

export default Map336Screen;
