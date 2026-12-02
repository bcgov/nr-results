import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { env } from '@/env';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import { DEFAULT_BASEMAP_URL, mapViewUrl } from './mapConfig';
import { activityMapPath, forestCoverMapPath, overlayMapPath, sitePlanMapPath } from './mapPaths';
import MapRoutes from './MapRoutes';
import { NO_GEOMETRY, PRINT_BUTTON, PRINT_LINK } from './MapScreen';
import type { MapLayer, MapView } from './mapsApi';

// The map library is mocked: Leaflet needs a real browser layout.
vi.mock('react-leaflet', () => ({
  MapContainer: ({ children, bounds }: { children: ReactNode; bounds?: unknown }) => (
    <div data-testid="map" data-bounds={JSON.stringify(bounds ?? null)}>
      {children}
    </div>
  ),
  TileLayer: ({ url }: { url: string }) => <div data-testid="basemap" data-url={url} />,
  GeoJSON: ({ data, style }: { data: MapLayer['featureCollection']; style: { color: string } }) => (
    <div data-testid="geojson" data-count={data.features.length} data-color={style.color} />
  ),
}));

const api = vi.hoisted(() => ({
  getSitePlanMap: vi.fn(),
  getForestCoverMap: vi.fn(),
  getActivityMap: vi.fn(),
  getOverlayMap: vi.fn(),
}));
vi.mock('./mapsApi', () => api);

const header = {
  orgUnitName: 'DCK - Chilliwack',
  forestFileId: 'A12345',
  openingNumber: ' 92H 001 1.1 22',
  openingLocnName: 'Creek',
  cpTm: '1/TM1',
  openingId: '42',
  clientName: 'ACME LTD',
  cutBlockId: 'B1',
  grossArea: '12.5',
  clientLocnCode: '00',
  date: '2020-01-02 03:04:05',
  atuCompletionDate: '2020-05-06',
  activityArea: '3.2 HA',
};

const layer = (id: MapLayer['id'], title: string, n = 1): MapLayer => ({
  id,
  title,
  featureCollection: {
    type: 'FeatureCollection',
    features: Array.from({ length: n }, (_, i) => ({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [-123, 49 + i] },
      properties: { standardsUnitId: `SU${i}` },
    })),
  },
});

const view = (over: Partial<MapView> = {}): MapView => ({
  screen: 'RESULTS335',
  title: 'RESULTS335 - Site Plan Map',
  header,
  standardsUnits: [
    { standardsUnitId: 'A', netArea: '10', bgcZoneCode: 'CWH' },
    { standardsUnitId: 'B', netArea: '2', bgcZoneCode: 'IDF' },
  ],
  totalNar: '12.0',
  polygons: [],
  landStatusDate: '',
  historical: false,
  layers: [
    layer('opening', 'Silviculture Opening'),
    layer('standardsUnits', 'Stocking Standards Unit', 2),
  ],
  extent: { minX: -123.2, minY: 49.1, maxX: -123.1, maxY: 49.2 },
  albersExtent: { minX: 1000.4, minY: 2000.6, maxX: 1100.2, maxY: 2100.9 },
  ...over,
});

const renderAt = (path: string, initialEntries: string[] = [path]) =>
  render(
    <MemoryRouter initialEntries={initialEntries} initialIndex={initialEntries.length - 1}>
      <Routes>
        <Route path="/maps/*" element={<MapRoutes />} />
        <Route path="/openings/*" element={<p>opening screen</p>} />
        <Route path="/from" element={<p>caller screen</p>} />
      </Routes>
    </MemoryRouter>,
  );

describe('map paths', () => {
  it('builds the contract routes', () => {
    expect(sitePlanMapPath(42)).toBe('/maps/site-plan/42');
    expect(forestCoverMapPath(42)).toBe('/maps/forest-cover/42');
    expect(forestCoverMapPath(42, '2019-01-02 10:00:00')).toBe(
      '/maps/forest-cover/42?landStatusDate=2019-01-02',
    );
    expect(activityMapPath(42, 7)).toBe('/maps/activity/42/7');
    expect(overlayMapPath(42)).toBe('/maps/overlay/42');
  });
});

describe('MapView link (legacy mapviewurl.jsp)', () => {
  afterEach(() => {
    delete env.VITE_MAPVIEW_URL;
  });

  it('is hidden without a configured URL and appends the Albers extent otherwise', () => {
    expect(mapViewUrl(null)).toBeNull();
    env.VITE_MAPVIEW_URL = 'https://mapview.example/?runWorkflow=Startup';
    expect(mapViewUrl(null)).toBe('https://mapview.example/?runWorkflow=Startup');
    expect(mapViewUrl({ minX: 1000.4, minY: 2000.6, maxX: 1100.2, maxY: 2100.9 })).toBe(
      'https://mapview.example/?runWorkflow=Startup&extent=1000,2000,1101,2101',
    );
  });
});

describe('MapRoutes', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    document.body.classList.remove('results-map-printing');
  });

  it('335 shows the header, the transposed SU table and the layers over the BC basemap', async () => {
    api.getSitePlanMap.mockResolvedValue(view());
    renderAt('/maps/site-plan/42');

    expect(await screen.findByRole('heading', { name: 'Site Plan Map' })).toBeInTheDocument();
    expect(api.getSitePlanMap).toHaveBeenCalledWith(42);
    expect(screen.getByText('DCK - Chilliwack')).toBeInTheDocument();
    expect(screen.getByText('ACME LTD')).toBeInTheDocument();
    expect(screen.queryByText('Completion Date')).not.toBeInTheDocument();
    // <= 6 SUs: one column per SU and a Total column.
    const table = screen.getByRole('table');
    expect(within(table).getByRole('columnheader', { name: 'Total' })).toBeInTheDocument();
    expect(within(table).getByText('12.0')).toBeInTheDocument();

    expect(await screen.findByTestId('basemap')).toHaveAttribute('data-url', DEFAULT_BASEMAP_URL);
    const layers = screen.getAllByTestId('geojson');
    expect(layers.map((l) => l.getAttribute('data-count'))).toEqual(['1', '2']);
    expect(layers[0]).toHaveAttribute('data-color', '#e00000');
    expect(JSON.parse(screen.getByTestId('map').getAttribute('data-bounds') ?? 'null')).toEqual([
      [49.1, -123.2],
      [49.2, -123.1],
    ]);
    const legend = screen.getByRole('list', { name: 'Legend' });
    expect(within(legend).getByText('Silviculture Opening')).toBeInTheDocument();
    expect(within(legend).getByText('Stocking Standards Unit')).toBeInTheDocument();
    expect(screen.queryByText('Map View')).not.toBeInTheDocument();
  });

  it('335 lists more than six SUs vertically with the Total last', async () => {
    const units = Array.from({ length: 7 }, (_, i) => ({
      standardsUnitId: `U${i}`,
      netArea: '1',
      bgcZoneCode: 'CWH',
    }));
    api.getSitePlanMap.mockResolvedValue(view({ standardsUnits: units, totalNar: '7.0' }));
    renderAt('/maps/site-plan/42');
    const table = await screen.findByRole('table');
    expect(within(table).getByRole('columnheader', { name: 'Standard Unit' })).toBeInTheDocument();
    expect(within(table).getAllByRole('row')).toHaveLength(9);
    expect(within(table).getByRole('rowheader', { name: 'Total:' })).toBeInTheDocument();
  });

  it('Back returns to the calling screen, or the opening when opened directly', async () => {
    api.getSitePlanMap.mockResolvedValue(view());
    const user = userEvent.setup();
    const { unmount } = renderAt('/maps/site-plan/42', ['/from', '/maps/site-plan/42']);
    await user.click(await screen.findByRole('button', { name: 'Back' }));
    expect(screen.getByText('caller screen')).toBeInTheDocument();
    unmount();

    renderAt('/maps/site-plan/42');
    await user.click(await screen.findByRole('button', { name: 'Back' }));
    expect(screen.getByText('opening screen')).toBeInTheDocument();
  });

  it('shows the legacy message when the header is not found, and no map', async () => {
    api.getSitePlanMap.mockRejectedValue(
      new ApiRuleFailure(
        'failed',
        [
          {
            key: 'results.web.usr.database.record.noRecord',
            severity: 'ERROR',
            message: 'No records found.',
          },
        ],
        422,
      ),
    );
    renderAt('/maps/site-plan/42');
    expect(await screen.findByText('No records found.')).toBeInTheDocument();
    expect(screen.queryByTestId('map')).not.toBeInTheDocument();
  });

  it('says so when there is no geometry', async () => {
    api.getOverlayMap.mockResolvedValue(
      view({
        title: 'RESULTS342 - Site Plan And Forest Cover Overlay',
        layers: [layer('forestCover', 'Silviculture Forest Cover', 0)],
        extent: null,
        albersExtent: null,
      }),
    );
    renderAt('/maps/overlay/42');
    expect(await screen.findByText(NO_GEOMETRY)).toBeInTheDocument();
    expect(api.getOverlayMap).toHaveBeenCalledWith(42);
  });

  it('336 passes the land status date and shows the polygon table; Back goes to 320', async () => {
    api.getForestCoverMap.mockResolvedValue(
      view({
        title: 'RESULTS336 - Forest Cover Map',
        standardsUnits: [],
        polygons: [
          {
            standardsUnitId: 'A',
            silvPolygonNo: '7',
            silvPolygonArea: '3.5',
            referenceYear: '2019',
            siteIndex: '18',
            stockingStatusCode: 'MAT',
            stockingTypeCode: 'NAT',
            forestCoverId: '9',
            forestCoverLayerCode: 'I',
            totalStemsPerHa: '1000',
            totalWellSpacedStemsPerHa: '900',
            wellSpacedStemsPerHa: '800',
            freeGrowingStemsPerHa: '700',
            treeSpeciesCode: 'PL',
            avgAge: '40',
            avgHeight: '20',
            treeSpeciesPct: '60',
          },
        ],
        layers: [layer('forestCover', 'Silviculture Forest Cover')],
      }),
    );
    const user = userEvent.setup();
    renderAt('/maps/forest-cover/42?landStatusDate=2019-01-02');
    expect(await screen.findByRole('columnheader', { name: 'Poly #' })).toBeInTheDocument();
    expect(api.getForestCoverMap).toHaveBeenCalledWith(42, '2019-01-02');
    expect(screen.getByText('MAT')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Back' }));
    expect(screen.getByText('opening screen')).toBeInTheDocument();
  });

  it('337 shows Completion Date and Area Treated and offers Map View when configured', async () => {
    env.VITE_MAPVIEW_URL = 'https://mapview.example/?a=1';
    api.getActivityMap.mockResolvedValue(
      view({
        title: 'RESULTS337 - Activity Map',
        standardsUnits: [],
        layers: [layer('activity', 'Activity')],
      }),
    );
    renderAt('/maps/activity/42/7');
    expect(await screen.findByText('Completion Date')).toBeInTheDocument();
    expect(screen.getByText('3.2 HA')).toBeInTheDocument();
    expect(api.getActivityMap).toHaveBeenCalledWith(42, 7);
    expect(screen.getByRole('link', { name: 'Map View' })).toHaveAttribute(
      'href',
      'https://mapview.example/?a=1&extent=1000,2000,1101,2101',
    );
    delete env.VITE_MAPVIEW_URL;
  });

  it('opens the printer-friendly view in a new window; that view hides the shell and prints', async () => {
    api.getSitePlanMap.mockResolvedValue(view());
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    const print = vi.spyOn(window, 'print').mockImplementation(() => undefined);
    const user = userEvent.setup();
    const { unmount } = renderAt('/maps/site-plan/42');
    await user.click(await screen.findByText(PRINT_LINK));
    expect(open).toHaveBeenCalledWith('/maps/site-plan/42?mode=printer', '_blank', 'noopener');
    unmount();

    renderAt('/maps/site-plan/42?mode=printer');
    await user.click(await screen.findByRole('button', { name: PRINT_BUTTON }));
    expect(print).toHaveBeenCalled();
    expect(document.body).toHaveClass('results-map-printing');
    expect(screen.queryByRole('button', { name: 'Back' })).not.toBeInTheDocument();
    open.mockRestore();
    print.mockRestore();
  });
});
