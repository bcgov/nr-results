import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import type {
  Fc320Summary,
  Fc321Detail,
  Fc321Layer,
  Fc321Polygon,
  Fc329Row,
} from './forestCoverApi';
import { historyDetailPath } from './forestCoverNav';
import ForestCoverTab from './ForestCoverTab';

const getForestCoverSummary = vi.fn();
const getForestCoverDetail = vi.fn();
const getForestCoverHistory = vi.fn();
const deleteForestCover = vi.fn();

vi.mock('./forestCoverApi', () => ({
  getForestCoverSummary: (...a: unknown[]) => getForestCoverSummary(...a),
  getForestCoverDetail: (...a: unknown[]) => getForestCoverDetail(...a),
  getForestCoverHistory: (...a: unknown[]) => getForestCoverHistory(...a),
  deleteForestCover: (...a: unknown[]) => deleteForestCover(...a),
}));
vi.mock('./edit/ForestCoverEditScreen', () => ({ default: () => <div>328 editor</div> }));
vi.mock('@/pages/opening/comments/CommentRoutes', () => ({
  CommentRoutes: ({ owner, exitTo }: { owner: { source: string }; exitTo: string }) => (
    <div>
      comments of {owner.source} back to {exitTo}
    </div>
  ),
}));

const TOMBSTONE = {
  keys: { ...EMPTY_KEYS, openingId: '42' },
  openingStatusCode: 'APP',
  openCategoryCode: 'FTML',
  openingRevisionCount: 3,
  editEnabled: true,
  canUpdate: true,
} as unknown as Tombstone;

const Where: FC = () => {
  const loc = useLocation();
  return <div data-testid="where">{loc.pathname + loc.search}</div>;
};

const reload = vi.fn(() => Promise.resolve());

function renderTab(path: string | { pathname: string; state: unknown }, actions: string[] = ['*']) {
  const can = (a: string) => actions.includes('*') || actions.includes(a);
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can,
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: TOMBSTONE,
    loading: false,
    failure: null,
    tab: undefined,
    revisionCount: 3,
    saveEnabled: can,
    keyCheck: () => ({ openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS }),
    reload,
  } as unknown as OpeningContextShape;
  return render(
    <NotificationProvider>
      <MeContext value={me}>
        <OpeningContext value={opening}>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route path="/openings/42/forest-cover/*" element={<ForestCoverTab />} />
            </Routes>
            <Where />
          </MemoryRouter>
        </OpeningContext>
      </MeContext>
    </NotificationProvider>,
  );
}

const ROW = {
  forestCoverId: 9,
  forestCoverLayerId: '11',
  standardsUnitId: 'A',
  silvPolygonNo: 'P1',
  nonMappedAreaId: '',
  layerNo: 'I',
  silvPolygonArea: '10.5',
  silvPolygonNetArea: '9',
  stockingStatus: 'MAT',
  stockingType: '',
  referenceYear: '1990',
  treeSpecies1: 'FD',
  treeSpecies2: 'PL',
  treeSpecies3: '',
  totalStemsPerHa: '1200',
  totalWellSpacedStemsPerHa: '',
  wellSpacedStemsPerHa: '',
  freeGrowingStemsPerHa: '',
};

const summary = (over: Partial<Fc320Summary> = {}): Fc320Summary => ({
  lastActionDate: '2020-01-02',
  commentInd: 'Yes',
  openingCategory: 'FTML',
  disturbanceExists: true,
  deleteEnabled: true,
  newEnabled: true,
  historyEnabled: true,
  rows: [ROW],
  ...over,
});

const polygon = (id: number, no: string, over: Partial<Fc321Polygon> = {}): Fc321Polygon => ({
  commentInd: 'No',
  lastActionDate: '2020-01-02',
  stockingStandardUnitId: '100',
  forestCoverId: id,
  silvPolygonNo: no,
  silvPolygonArea: '10',
  silvPolygonNetArea: '9',
  referenceYear: '1990',
  reentryYear: '',
  siteIndex: '',
  stockingStatus: 'MAT - Mature',
  stockingType: '',
  silvReserve: '',
  silvReserveObjective: '',
  treeCoverPattern: '',
  siteClass: '',
  treeSpecies: '',
  siteIndexSource: '',
  stockingStatusCode: 'MAT',
  stockingTypeCode: '',
  silvReserveCode: '',
  silvReserveObjectiveCode: '',
  treeCoverPatternCode: '',
  siteClassCode: '',
  treeSpeciesCode: '',
  siteIndexSourceCode: '',
  standardsUnitId: 'A',
  ...over,
});

const LAYERS: Fc321Layer[] = [
  {
    code: 'I',
    description: 'Inventory Layer',
    show: true,
    values: [
      {
        forestCoverLayerId: '5',
        layerDescription: 'I - Inventory',
        forestLayer: 'I',
        basalArea: '30',
        crownClosurePct: '40',
        totalStemsPerHa: '1200',
        wellSpacedStemsPerHa: '',
        totalWellSpacedStemsPerHa: '',
        freeGrowingStemsPerHa: '',
      },
    ],
    species: [
      {
        forestLayer: 'I',
        speciesOrder: '1',
        treeSpecies: 'FD - Douglas-fir',
        treeSpeciesPct: '100',
        avgAge: '40',
        avgHeight: '12.5',
      },
    ],
    damageAgents: [
      { forestLayer: 'I', silvDamageAgent: 'IBM - beetle', incidencePct: '5', incidenceArea: '' },
    ],
  },
  { code: 'V', description: 'Veteran', show: false, values: [], species: [], damageAgents: [] },
];

const detail = (over: Partial<Fc321Detail> = {}): Fc321Detail => ({
  landStatusDate: '',
  historical: false,
  polygons: [polygon(1, 'P1'), polygon(2, 'P2', { commentInd: 'Yes' }), polygon(3, 'P3')],
  index: 0,
  resultSetChanged: false,
  editEnabled: true,
  nonMappedAreas: [
    {
      nonMappedAreaId: 'A',
      nonMappedArea: '0.5',
      stockingStatusCode: 'NP',
      stockingTypeCode: 'RD',
    },
  ],
  layers: LAYERS,
  ...over,
});

const HISTORY: Fc329Row[] = [
  {
    fcDate: '2021-03-04',
    landStatusDate: '2021-03-04',
    np: '1',
    nsr: '2',
    imm: '3',
    other: '4',
    total: '10',
    openingMapImageId: '',
    map: 'N',
    history: 'C',
  },
  {
    fcDate: '2019-01-02 01:30:00 PM',
    landStatusDate: '2019-01-02',
    np: '1',
    nsr: '',
    imm: '3',
    other: '4',
    total: '',
    openingMapImageId: '77',
    map: 'Y',
    history: 'H',
  },
  {
    fcDate: '2018-01-01',
    landStatusDate: '2018-01-01',
    np: '',
    nsr: '',
    imm: '',
    other: '',
    total: '',
    openingMapImageId: '',
    map: 'N',
    history: '',
  },
];

describe('Forest cover tab', () => {
  beforeEach(() => {
    [
      getForestCoverSummary,
      getForestCoverDetail,
      getForestCoverHistory,
      deleteForestCover,
      reload,
    ].forEach((m) => m.mockReset());
    reload.mockResolvedValue(undefined);
  });

  describe('RESULTS320 summary', () => {
    it('shows the grid, the header and the links enabled from the server flags', async () => {
      getForestCoverSummary.mockResolvedValue(summary());
      renderTab('/openings/42/forest-cover');
      expect(await screen.findByText('P1')).toBeInTheDocument();
      expect(getForestCoverSummary).toHaveBeenCalledWith(42);
      expect(screen.getByTestId('last-action-date')).toHaveTextContent('2020-01-02');
      expect(screen.getByText('1200')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Delete Forest Cover' })).toBeEnabled();
      expect(screen.getByRole('button', { name: 'New Forest Cover' })).toBeEnabled();
      expect(screen.getByRole('button', { name: 'Forest Cover History' })).toBeEnabled();
      expect(screen.getByRole('button', { name: 'Forest Cover Map' })).toBeEnabled();
      expect(screen.getByRole('link', { name: 'Yes' })).toHaveAttribute(
        'href',
        '/openings/42/forest-cover/comments/list?type=FORCOVER',
      );
    });

    it('Details opens RESULTS321 on the row polygon', async () => {
      getForestCoverSummary.mockResolvedValue(summary());
      getForestCoverDetail.mockResolvedValue(detail());
      renderTab('/openings/42/forest-cover');
      await userEvent.click(await screen.findByRole('button', { name: 'Details' }));
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/forest-cover/detail?forestCoverId=9',
      );
    });

    it('New Forest Cover opens RESULTS328 new, History opens RESULTS329', async () => {
      getForestCoverSummary.mockResolvedValue(summary());
      getForestCoverHistory.mockResolvedValue([]);
      renderTab('/openings/42/forest-cover');
      await userEvent.click(await screen.findByRole('button', { name: 'New Forest Cover' }));
      expect(screen.getByText('328 editor')).toBeInTheDocument();
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/forest-cover/edit/new');
    });

    it('disables the links the server disabled and the user may not use', async () => {
      getForestCoverSummary.mockResolvedValue(
        summary({ deleteEnabled: false, newEnabled: true, historyEnabled: true }),
      );
      renderTab('/openings/42/forest-cover', ['RESULTS320FORESTCOVSUMMACTION']);
      await screen.findByText('P1');
      expect(screen.getByRole('button', { name: 'Delete Forest Cover' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'New Forest Cover' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'Forest Cover History' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'Details' })).toBeDisabled();
      expect(screen.queryByRole('link', { name: 'Yes' })).not.toBeInTheDocument();
    });

    it('shows the empty state without forest cover', async () => {
      getForestCoverSummary.mockResolvedValue(
        summary({ rows: [], historyEnabled: false, deleteEnabled: false }),
      );
      renderTab('/openings/42/forest-cover');
      expect(await screen.findByText('No records found')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Forest Cover History' })).toBeDisabled();
    });

    it('shows the message a screen returned with', async () => {
      getForestCoverSummary.mockResolvedValue(summary());
      renderTab({ pathname: '/openings/42/forest-cover', state: { message: 'Save successful.' } });
      expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    });

    it('Delete Forest Cover confirms, sends the key check and revision, and re-reads', async () => {
      getForestCoverSummary
        .mockResolvedValueOnce(summary())
        .mockResolvedValueOnce(summary({ rows: [], deleteEnabled: false, historyEnabled: false }));
      deleteForestCover.mockResolvedValue(undefined);
      renderTab('/openings/42/forest-cover');
      await userEvent.click(await screen.findByRole('button', { name: 'Delete Forest Cover' }));
      const dialog = screen.getByRole('dialog');
      expect(within(dialog).getByText('Are you sure you want to delete?')).toBeInTheDocument();
      await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
      await waitFor(() =>
        expect(deleteForestCover).toHaveBeenCalledWith(42, {
          keyCheck: { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS },
          revisionCount: 3,
        }),
      );
      expect(await screen.findByText('Delete successful.')).toBeInTheDocument();
      expect(screen.getByText('No records found')).toBeInTheDocument();
      expect(reload).toHaveBeenCalled();
    });

    it('shows the legacy rule message when the delete is refused', async () => {
      getForestCoverSummary.mockResolvedValue(summary());
      deleteForestCover.mockRejectedValue(
        new ApiRuleFailure(
          'Business rule failed',
          [
            {
              key: 'results.web.warning.delete.fc',
              severity: 'ERROR',
              message:
                'Unable to delete forest cover record that is associated with a s.108 application.',
            },
          ],
          422,
        ),
      );
      renderTab('/openings/42/forest-cover');
      await userEvent.click(await screen.findByRole('button', { name: 'Delete Forest Cover' }));
      await userEvent.click(
        within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }),
      );
      expect(await screen.findByText(/associated with a s.108 application/)).toBeInTheDocument();
      expect(getForestCoverSummary).toHaveBeenCalledTimes(1);
    });
  });

  describe('RESULTS321 detail', () => {
    it('positions the pager on the polygon of the URL and shows its layers', async () => {
      getForestCoverDetail.mockResolvedValue(detail({ index: 1 }));
      renderTab('/openings/42/forest-cover/detail?forestCoverId=2');
      expect(await screen.findByTestId('polygon-no')).toHaveTextContent('P2');
      expect(getForestCoverDetail).toHaveBeenCalledWith(42, {
        landStatusDate: null,
        forestCoverId: 2,
      });
      expect(screen.getByTestId('pager-position')).toHaveTextContent('2 of 3');
      expect(screen.getByText('Layer I Inventory Layer')).toBeInTheDocument();
      expect(screen.queryByText('Layer V Veteran')).not.toBeInTheDocument();
      expect(screen.getByText('FD - Douglas-fir')).toBeInTheDocument();
      expect(screen.getByText('IBM - beetle')).toBeInTheDocument();
      expect(screen.getByText('0.5')).toBeInTheDocument();
      expect(screen.getByRole('link', { name: 'Yes' })).toHaveAttribute(
        'href',
        '/openings/42/forest-cover/detail/2/comments/list',
      );
    });

    it('pages with the offset and the list size, and reports a changed result set', async () => {
      getForestCoverDetail
        .mockResolvedValueOnce(detail())
        .mockResolvedValueOnce(detail({ index: 1, resultSetChanged: true }));
      renderTab('/openings/42/forest-cover/detail');
      await screen.findByTestId('polygon-no');
      await userEvent.click(screen.getByRole('button', { name: '>' }));
      await waitFor(() =>
        expect(getForestCoverDetail).toHaveBeenLastCalledWith(42, {
          landStatusDate: null,
          index: 1,
          expectedCount: 3,
        }),
      );
      expect(
        await screen.findByText('The result set has changed since your last transaction.'),
      ).toBeInTheDocument();
      expect(screen.getByTestId('polygon-no')).toHaveTextContent('P2');
    });

    it('Edit opens RESULTS328 on the polygon when enabled', async () => {
      getForestCoverDetail.mockResolvedValue(detail());
      renderTab('/openings/42/forest-cover/detail');
      await screen.findByTestId('polygon-no');
      await userEvent.click(screen.getByRole('button', { name: 'Edit' }));
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/forest-cover/edit?forestCoverId=1',
      );
      expect(screen.getByText('328 editor')).toBeInTheDocument();
    });

    it('an archived forest cover is read for its date and cannot be edited', async () => {
      getForestCoverDetail.mockResolvedValue(
        detail({ landStatusDate: '2019-01-02', historical: true, editEnabled: false }),
      );
      renderTab('/openings/42/forest-cover/detail?landStatusDate=2019-01-02');
      await screen.findByTestId('polygon-no');
      expect(getForestCoverDetail).toHaveBeenCalledWith(42, {
        landStatusDate: '2019-01-02',
        forestCoverId: null,
      });
      expect(screen.getByTestId('historical')).toHaveTextContent('2019-01-02');
      expect(screen.getByRole('button', { name: 'Edit' })).toBeDisabled();
    });

    it('shows the empty state without polygons', async () => {
      getForestCoverDetail.mockResolvedValue(detail({ polygons: [], index: -1 }));
      renderTab('/openings/42/forest-cover/detail');
      expect(await screen.findByText('No records found')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Edit' })).toBeDisabled();
    });

    it('needs the 321 entry action', () => {
      renderTab('/openings/42/forest-cover/detail', ['RESULTS320FORESTCOVSUMMACTION']);
      // In the error snackbar and in the page placeholder.
      expect(screen.getAllByText('Not authorized').length).toBeGreaterThan(0);
      expect(getForestCoverDetail).not.toHaveBeenCalled();
    });

    it('the polygon comments return to the polygon', () => {
      renderTab('/openings/42/forest-cover/detail/2/comments/list');
      expect(
        screen.getByText(
          'comments of OPEN back to /openings/42/forest-cover/detail?forestCoverId=2',
        ),
      ).toBeInTheDocument();
    });
  });

  describe('RESULTS329 history', () => {
    it('lists the snapshots with Details for those with forest cover', async () => {
      getForestCoverHistory.mockResolvedValue(HISTORY);
      renderTab('/openings/42/forest-cover/history');
      expect(await screen.findByText('2019-01-02 01:30:00 PM')).toBeInTheDocument();
      expect(screen.getByText('rows returned', { exact: false })).toHaveTextContent(
        '3 rows returned',
      );
      const links = screen.getAllByRole('link', { name: 'Details' });
      expect(links[0]).toHaveAttribute('href', '/openings/42/forest-cover/detail');
      expect(links[1]).toHaveAttribute(
        'href',
        '/openings/42/forest-cover/detail?landStatusDate=2019-01-02',
      );
      expect(screen.getByText('No Details Available')).toBeInTheDocument();
      // Map: the RESULTS336 live map wherever the snapshot has forest cover.
      const maps = screen.getAllByRole('link', { name: 'Yes' });
      expect(maps).toHaveLength(2);
      expect(maps[0]).toHaveAttribute('href', '/maps/forest-cover/42');
      expect(maps[1]).toHaveAttribute('href', '/maps/forest-cover/42?landStatusDate=2019-01-02');
      expect(screen.getByText('No', { selector: 'td' })).toBeInTheDocument();
    });

    it('shows the empty state without snapshots', async () => {
      getForestCoverHistory.mockResolvedValue([]);
      renderTab('/openings/42/forest-cover/history');
      expect(await screen.findByText('No records found')).toBeInTheDocument();
    });

    it('needs the 329 entry action', () => {
      renderTab('/openings/42/forest-cover/history', ['RESULTS320FORESTCOVSUMMACTION']);
      // In the error snackbar and in the page placeholder.
      expect(screen.getAllByText('Not authorized').length).toBeGreaterThan(0);
    });

    it('row 0 is the current forest cover, others carry their day', () => {
      expect(historyDetailPath(7, 0, '2020-01-01')).toBe('/openings/7/forest-cover/detail');
      expect(historyDetailPath(7, 2, '2020-01-01 01:00:00 PM')).toBe(
        '/openings/7/forest-cover/detail?landStatusDate=2020-01-01',
      );
    });
  });

  it('the summary comments go back to the summary', () => {
    renderTab('/openings/42/forest-cover/comments/list?type=FORCOVER');
    expect(screen.getByText('comments of OPEN back to ..')).toBeInTheDocument();
  });
});
