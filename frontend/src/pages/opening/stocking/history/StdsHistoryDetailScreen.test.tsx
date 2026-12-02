import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';

import type { StdsHistory314Detail, StdsHistoryEvent, StdsHistoryUnit } from './historyApi';
import StdsHistoryDetailScreen, { layerTabStatus, suStatus } from './StdsHistoryDetailScreen';

const getStdsHistoryDetail = vi.fn();
vi.mock('./historyApi', () => ({
  getStdsHistoryDetail: (...a: unknown[]) => getStdsHistoryDetail(...a),
}));

const ev = (id: string, amd: string): StdsHistoryEvent => ({
  stockingEventHistoryId: id,
  actionCode: 'AMD',
  amendmentNumber: amd,
  suCount: '1',
  totalNar: '10',
  submittedByUserId: 'IDIR\\A',
  esfSubmissionId: '',
  amendmentEventTimestamp: '2020-01-02 01:30 PM',
  approvedByUserId: '',
  approvedDate: '',
  actionDescription: 'Opening Amended',
});

const su = (event: string, over: Partial<StdsHistoryUnit> = {}): StdsHistoryUnit => ({
  stockingEventHistoryId: event,
  stockingStandardUnitId: '100',
  suId: 'A',
  standardsRegimeId: '',
  netArea: '10',
  maxSoilDisturbance: '5',
  varianceInd: '',
  regenDelayOffsetYears: '4',
  regenObligationInd: 'Y',
  noRegenEarlyOffsetYears: '',
  noRegenLateOffsetYears: '',
  freeGrowingEarlyOffsetYears: '12',
  freeGrowingLateOffsetYears: '20',
  amendmentRationaleComment: '',
  standardsRegimeName: '',
  expiryDate: '',
  standardsObjective: '',
  geographicDescription: '',
  bgcZoneCode: 'ICH',
  bgcSubzoneCode: '',
  bgcVariant: '',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
  singleLayerInd: 'Y',
  layers: [
    {
      layerId: '7',
      layerCode: 'I',
      targetStocking: '1200',
      minHorizontal: '2',
      minPreferred: '',
      minPostSpacing: '',
      maxPostSpacing: '',
      maxConiferous: '',
      relativeHeight: '',
      treeSizeUnitCode: '',
      residualBasalArea: '',
      minStockingStandard: '700',
      species: [
        { speciesCode: 'FD', speciesDesc: 'Douglas-fir', minHeight: '1', preferredInd: 'Y' },
      ],
    },
  ],
  ...over,
});

const DETAIL: StdsHistory314Detail = {
  suIds: ['100', '101'],
  base: ev('20', '2'),
  compare: ev('10', '1'),
  baseUnit: su('20', { netArea: '12' }),
  compareUnit: su('10'),
};

function renderScreen(path = '/openings/42/stocking-standards/history/20') {
  const opening = { openingId: 42 } as unknown as OpeningContextShape;
  return render(
    <OpeningContext value={opening}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route
            path="/openings/42/stocking-standards/history/:eventId"
            element={<StdsHistoryDetailScreen />}
          />
        </Routes>
      </MemoryRouter>
    </OpeningContext>,
  );
}

describe('RESULTS314 Stocking Standard History Details', () => {
  beforeEach(() => getStdsHistoryDetail.mockReset());

  it('shows the previous value and the changed current value in red', async () => {
    getStdsHistoryDetail.mockResolvedValue(DETAIL);
    renderScreen();
    const nar = await screen.findByTestId('nar');
    expect(nar).toHaveTextContent('10 (12)');
    expect(within(nar).getByText('(12)')).toHaveClass('changed');
    expect(screen.getByTestId('su')).toHaveTextContent('A');
    expect(screen.getByTestId('target')).toHaveTextContent('1200');
    expect(screen.getByText('FD - Douglas-fir')).toBeInTheDocument();
    expect(screen.getByText('Amendment Rationale(1 - Opening Amended)')).toBeInTheDocument();
    expect(getStdsHistoryDetail).toHaveBeenCalledWith(42, '20', null);
  });

  it('pages over the SUs of both events', async () => {
    getStdsHistoryDetail.mockResolvedValue(DETAIL);
    renderScreen();
    expect(await screen.findByTestId('pager-position')).toHaveTextContent('1 of 2');
    await userEvent.click(screen.getByRole('button', { name: '>' }));
    await waitFor(() => expect(getStdsHistoryDetail).toHaveBeenLastCalledWith(42, '20', '101'));
  });

  it('marks an SU added in the selected event', async () => {
    getStdsHistoryDetail.mockResolvedValue({ ...DETAIL, compareUnit: null });
    renderScreen();
    expect(await screen.findByTestId('su-status')).toHaveTextContent('(added)');
  });

  it('defaults to layer 4 for a multi-layer SU and flags a conversion', async () => {
    getStdsHistoryDetail.mockResolvedValue({
      ...DETAIL,
      baseUnit: su('20', {
        singleLayerInd: 'N',
        layers: [{ ...su('20').layers[0], layerId: '8', layerCode: '4', targetStocking: '900' }],
      }),
    });
    renderScreen();
    expect(await screen.findByRole('tab', { name: 'Layer 4 - Regen' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    expect(screen.getByTestId('layer-tab-status')).toHaveTextContent('(Single Layer)');
    await userEvent.click(screen.getByRole('tab', { name: 'Single' }));
    expect(screen.getByTestId('target')).toHaveTextContent('1200');
  });
});

describe('StandardsHistoryFieldManager', () => {
  it('SU status needs both events', () => {
    const none = { ...ev('', ''), stockingEventHistoryId: '' };
    const blank = su('', { stockingStandardUnitId: '' });
    expect(suStatus(ev('20', ''), ev('10', ''), blank, su('10'))).toBe('(deleted)');
    expect(suStatus(ev('20', ''), ev('10', ''), su('20'), blank)).toBe('(added)');
    expect(suStatus(ev('20', ''), none, su('20'), blank)).toBe('');
  });

  it('layer tab status', () => {
    expect(layerTabStatus(su('20'), su('10', { singleLayerInd: 'N' }))).toBe('(Multi Layer)');
    expect(layerTabStatus(su('20', { singleLayerInd: 'N' }), su('10'))).toBe('(Single Layer)');
    expect(layerTabStatus(su('20'), su('10'))).toBe('');
  });
});
