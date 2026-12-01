import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import type * as LandStatusApiModule from './landStatusApi';
import { forestCoverDetailPath, type LandStatus, type LandStatusRow } from './landStatusApi';
import LandStatusScreen, { FC_DETAIL_ACTION } from './LandStatusScreen';

const getLandStatus = vi.fn();

vi.mock('./landStatusApi', async (orig) => ({
  ...(await orig<typeof LandStatusApiModule>()),
  getLandStatus: (...a: unknown[]) => getLandStatus(...a),
}));

const TOMBSTONE: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42' },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '',
  forestCoverArea: '',
  openingGrossArea: '',
  openCategoryCode: 'FTML',
  openingRevisionCount: 1,
  editEnabled: true,
  canUpdate: false,
};

const row = (date: string, grand: string): LandStatusRow => ({
  openingLandStatusDate: date,
  npUnnArea: '1.0',
  npNatArea: '2.0',
  npForArea: '3.0',
  totalNp: '6.0',
  nsrNplArea: '4.0',
  nsrPlArea: '5.0',
  nsrNatArea: '6.0',
  totalNsr: '15.0',
  srArtArea: '7.0',
  srNatArea: '8.0',
  totalImm: '15.0',
  matArea: '9.0',
  ncBrArea: '10.0',
  totalOther: '19.0',
  fgNormArea: '11.0',
  grandTotal: grand,
});

const DATA: LandStatus = {
  postHarvestInd: 'Yes',
  regenInd: 'No',
  freeGrowInd: 'No',
  rows: [row('2022-05-06', '55.0'), row('2019-01-02', '44.0')],
};

const Where: FC = () => {
  const loc = useLocation();
  return <div data-testid="where">{loc.pathname + loc.search}</div>;
};

function renderScreen(actions: string[]) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: TOMBSTONE,
    loading: false,
    failure: null,
    tab: undefined,
  } as unknown as OpeningContextShape;
  return render(
    <MeContext value={me}>
      <OpeningContext value={opening}>
        <MemoryRouter initialEntries={['/openings/42/land-status']}>
          <Routes>
            <Route path="/openings/42/land-status" element={<LandStatusScreen />} />
            <Route path="*" element={<Where />} />
          </Routes>
        </MemoryRouter>
      </OpeningContext>
    </MeContext>,
  );
}

describe('RESULTS330 Land Status', () => {
  beforeEach(() => {
    getLandStatus.mockReset();
  });

  it('shows the indicators and the newest record with its totals', async () => {
    getLandStatus.mockResolvedValue(DATA);
    renderScreen(['RESULTS330LANDSTATUSACTION', FC_DETAIL_ACTION]);
    expect(await screen.findByTestId('status-date')).toHaveTextContent('2022-05-06');
    expect(getLandStatus).toHaveBeenCalledWith(42);
    expect(
      screen.getByText('All post-harvest obligations declared met on the opening?'),
    ).toBeInTheDocument();
    expect(screen.getByTestId('postHarvestInd')).toHaveTextContent('Yes');
    expect(screen.getByTestId('regenInd')).toHaveTextContent('No');
    expect(screen.getByTestId('freeGrowInd')).toHaveTextContent('No');
    expect(screen.getByTestId('totalNp')).toHaveTextContent('6.0');
    expect(screen.getByTestId('totalOther')).toHaveTextContent('19.0');
    expect(screen.getByTestId('grandTotal')).toHaveTextContent('55.0');
    expect(screen.getByTestId('fgNormArea')).toHaveTextContent('11.0');
    expect(screen.getByText('rows returned')).toBeInTheDocument();
  });

  it('pages one record at a time', async () => {
    getLandStatus.mockResolvedValue(DATA);
    renderScreen(['RESULTS330LANDSTATUSACTION']);
    await screen.findByTestId('status-date');
    await userEvent.click(screen.getByRole('button', { name: 'Page 2' }));
    expect(screen.getByTestId('status-date')).toHaveTextContent('2019-01-02');
    expect(screen.getByTestId('grandTotal')).toHaveTextContent('44.0');
  });

  it('Forest Cover Details opens the current forest cover for the first record', async () => {
    getLandStatus.mockResolvedValue(DATA);
    renderScreen(['RESULTS330LANDSTATUSACTION', FC_DETAIL_ACTION]);
    await screen.findByTestId('status-date');
    await userEvent.click(screen.getByRole('button', { name: 'Forest Cover Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/forest-cover/detail');
    expect(screen.getByTestId('where')).not.toHaveTextContent('landStatusDate');
  });

  it('Forest Cover Details opens the archived forest cover at a later record date', async () => {
    getLandStatus.mockResolvedValue(DATA);
    renderScreen(['RESULTS330LANDSTATUSACTION', FC_DETAIL_ACTION]);
    await screen.findByTestId('status-date');
    await userEvent.click(screen.getByRole('button', { name: 'Page 2' }));
    await userEvent.click(screen.getByRole('button', { name: 'Forest Cover Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent(
      '/openings/42/forest-cover/detail?landStatusDate=2019-01-02',
    );
  });

  it('Forest Cover Details is disabled without the FCDetail grant', async () => {
    getLandStatus.mockResolvedValue(DATA);
    renderScreen(['RESULTS330LANDSTATUSACTION']);
    await screen.findByTestId('status-date');
    expect(screen.getByRole('button', { name: 'Forest Cover Details' })).toBeDisabled();
  });

  it('shows the empty state and hides the indicators when there are no rows', async () => {
    getLandStatus.mockResolvedValue({ ...DATA, rows: [] });
    renderScreen(['RESULTS330LANDSTATUSACTION']);
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(screen.queryByTestId('postHarvestInd')).not.toBeInTheDocument();
  });

  it('shows the legacy message when the load fails', async () => {
    getLandStatus.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.error.opening.licensee',
            severity: 'ERROR',
            message: 'You are not authorized to view this opening.',
          },
        ],
        422,
      ),
    );
    renderScreen(['RESULTS330LANDSTATUSACTION']);
    await waitFor(() =>
      expect(screen.getByText('You are not authorized to view this opening.')).toBeInTheDocument(),
    );
  });

  it('builds the forest cover detail path', () => {
    expect(forestCoverDetailPath(7, 0, '2020-01-01')).toBe('/openings/7/forest-cover/detail');
    expect(forestCoverDetailPath(7, 1, '2020-01-01')).toBe(
      '/openings/7/forest-cover/detail?landStatusDate=2020-01-01',
    );
  });
});
