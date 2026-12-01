import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import type * as StockingApiModule from './stockingApi';
import type { Ssu310Screen, Ssu310Unit } from './stockingApi';
import { unit } from './stockingTestUtils';
import StockingStandardsTab from './StockingStandardsTab';

const getStockingStandards = vi.fn();
const getSuLayers = vi.fn();
const checkChangeMode = vi.fn();
const createAmendment = vi.fn();
const submitAmendment = vi.fn();
const getStdsHistory = vi.fn();
const getStdsHistoryDetail = vi.fn();

vi.mock('./stockingApi', async (orig) => ({
  ...(await orig<typeof StockingApiModule>()),
  getStockingStandards: (...a: unknown[]) => getStockingStandards(...a),
  getSuLayers: (...a: unknown[]) => getSuLayers(...a),
  checkChangeMode: (...a: unknown[]) => checkChangeMode(...a),
  createAmendment: (...a: unknown[]) => createAmendment(...a),
  submitAmendment: (...a: unknown[]) => submitAmendment(...a),
}));
vi.mock('./history/historyApi', () => ({
  getStdsHistory: (...a: unknown[]) => getStdsHistory(...a),
  getStdsHistoryDetail: (...a: unknown[]) => getStdsHistoryDetail(...a),
}));
vi.mock('./edit/SuEditTab', () => ({ default: () => <div>311 editor</div> }));
vi.mock('./amendment/AmendmentTab', () => ({ default: () => <div>312 amendment</div> }));
vi.mock('@/pages/opening/comments/CommentRoutes', () => ({
  CommentRoutes: ({
    owner,
    exitTo,
    excludeMilestone,
  }: {
    owner: { stockingStandardUnitId: number };
    exitTo: string;
    excludeMilestone: boolean;
  }) => (
    <div>
      comments of {owner.stockingStandardUnitId} back to {exitTo}{' '}
      {excludeMilestone ? 'no-milestone' : ''}
    </div>
  ),
}));

const TOMBSTONE = {
  keys: { ...EMPTY_KEYS, openingId: '42' },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME',
  openCategoryCode: 'FTML',
  openingRevisionCount: 3,
  editEnabled: true,
  canUpdate: true,
} as unknown as Tombstone;

const screenOf = (units: Ssu310Unit[], status = 'APP'): Ssu310Screen => ({
  openingStatusCode: status,
  approveDate: '2010-01-01',
  openingRevisionCount: 3,
  spatialRequiredInd: 'N',
  units,
});

const Where: FC = () => {
  const loc = useLocation();
  return <div data-testid="where">{loc.pathname + loc.search}</div>;
};

const reload = vi.fn(() => Promise.resolve());

function renderTab(path: string, actions: string[] = ['*']) {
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
    saveEnabled: can,
    keyCheck: () => ({ openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS }),
    reload,
  } as unknown as OpeningContextShape;
  return render(
    <MeContext value={me}>
      <OpeningContext value={opening}>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route path="/openings/42/stocking-standards/*" element={<StockingStandardsTab />} />
          </Routes>
          <Where />
        </MemoryRouter>
      </OpeningContext>
    </MeContext>,
  );
}

const TWO = [
  unit(),
  unit({
    stockingStandardUnitId: 101,
    standardsUnitId: 'B',
    standardsRegimeId: '55',
    additionalStandards: 'Retain wildlife trees.',
    additionalStandardsYn: 'Yes',
    fspLinks: [{ fspId: '7', amendmentNumber: '2' }],
  }),
];

describe('Stocking standards tab', () => {
  beforeEach(() => {
    [
      getStockingStandards,
      getSuLayers,
      checkChangeMode,
      createAmendment,
      submitAmendment,
      getStdsHistory,
      getStdsHistoryDetail,
      reload,
    ].forEach((m) => m.mockReset());
    reload.mockResolvedValue(undefined);
    getSuLayers.mockResolvedValue([
      {
        layer: 'I - Inventory Layer',
        preferredSpecies: 'FD/1,  PL/2',
        acceptableSpecies: 'SX/1',
        targetStocking: '1200',
        minStockingStandard: '700',
        minPrefStockingStandard: '600',
        minHorizontalDistance: '2',
        residualBasalArea: '',
        minPostSpacing: '',
        maxPostSpacing: '',
        maxConifer: '',
        htToComp: '',
      },
    ]);
  });

  it('shows RESULTS310 at the index with the first SU and its layers', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards');
    expect(await screen.findByTestId('su')).toHaveTextContent('A');
    expect(screen.getByTestId('pager-position')).toHaveTextContent('1 of 2');
    expect(screen.getByTestId('max-soil')).toHaveTextContent('5%');
    expect(await screen.findByText('FD/1, PL/2')).toBeInTheDocument();
    // The inventory layer's name cell is blank.
    expect(screen.queryByText('I - Inventory Layer')).not.toBeInTheDocument();
    expect(getSuLayers).toHaveBeenCalledWith(42, 100);
  });

  it('positions on ?suId= and pages with the VCR, re-reading the list', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards?suId=101');
    expect(await screen.findByTestId('su')).toHaveTextContent('B');
    await userEvent.click(screen.getByRole('button', { name: '<' }));
    await waitFor(() => expect(screen.getByTestId('su')).toHaveTextContent('A'));
    expect(getStockingStandards).toHaveBeenCalledTimes(2);
  });

  it('positions on ?su= (RESULTS110 Details)', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards?su=b');
    expect(await screen.findByTestId('su')).toHaveTextContent('B');
  });

  it('a pager move past a shortened list goes back to the first SU with the legacy error', async () => {
    getStockingStandards.mockResolvedValueOnce(screenOf(TWO));
    getStockingStandards.mockResolvedValue(screenOf([TWO[0]]));
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('button', { name: '>' }));
    expect(
      await screen.findByText('Data has modified, please reload data before making changes.'),
    ).toBeInTheDocument();
    expect(screen.getByTestId('su')).toHaveTextContent('A');
  });

  it('shows the empty state for an opening without SUs, Correction still enabled', async () => {
    getStockingStandards.mockResolvedValue(screenOf([]));
    renderTab('/openings/42/stocking-standards');
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Correction' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Minor Amendment' })).toBeDisabled();
  });

  it('a mode button asks for the attestation, checks the status, then opens 311', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    checkChangeMode.mockResolvedValue(undefined);
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('button', { name: 'Correction' }));
    expect(screen.getByText(/I attest that the changes I am about to make/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Accept' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/stocking-standards/edit?suId=100&mode=correction',
      ),
    );
    expect(checkChangeMode).toHaveBeenCalledWith(42, 'correction');
    expect(screen.getByText('311 editor')).toBeInTheDocument();
  });

  it("Don't Accept closes the popup without a request", async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('button', { name: 'Minor Amendment' }));
    await userEvent.click(screen.getByRole('button', { name: "Don't Accept" }));
    expect(checkChangeMode).not.toHaveBeenCalled();
  });

  it('a refused mode button shows the legacy message and stays', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    checkChangeMode.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.usr.database.record.openingInAmdStatus',
            severity: 'ERROR',
            message:
              'Corrections and Minor Amendments cannot be applied to openings that are currently being amended.',
          },
        ],
        422,
      ),
    );
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('button', { name: 'Correction' }));
    await userEvent.click(screen.getByRole('button', { name: 'Accept' }));
    expect(
      await screen.findByText(
        'Corrections and Minor Amendments cannot be applied to openings that are currently being amended.',
      ),
    ).toBeInTheDocument();
    expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/stocking-standards');
  });

  it('Amendment on an APP opening asks, creates the amendment and opens 312', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    createAmendment.mockResolvedValue({ written: true, messages: [] });
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('button', { name: 'Amendment' }));
    await userEvent.click(screen.getByRole('button', { name: 'Accept' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/stocking-standards/amendment?suId=100',
      ),
    );
    expect(createAmendment).toHaveBeenCalledWith(42, expect.objectContaining({ openingId: 42 }));
    expect(reload).toHaveBeenCalled();
  });

  it('Amendment on an AMD opening goes straight on (no popup), and Submit is shown', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO, 'AMD'));
    createAmendment.mockResolvedValue({ written: false, messages: [] });
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    expect(screen.getByRole('button', { name: 'Submit Amendment' })).toBeEnabled();
    expect(screen.getByRole('link', { name: 'Amendment Proposed' })).toHaveAttribute(
      'href',
      '/openings/42/stocking-standards/amendment?suId=100',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Amendment' }));
    await waitFor(() => expect(screen.getByText('312 amendment')).toBeInTheDocument());
    expect(screen.queryByText(/I attest/)).not.toBeInTheDocument();
  });

  it('Submit Amendment asks for the certification, submits with the loaded revision, says Save successful.', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO, 'AMD'));
    submitAmendment.mockResolvedValue({
      written: true,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('button', { name: 'Submit Amendment' }));
    expect(screen.getByText(/appropriate professional certification/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Accept' }));
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(submitAmendment).toHaveBeenCalledWith(42, expect.anything(), 3);
  });

  it('buttons follow the user grants (VIEW sees them disabled)', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards', ['RESULTS310STOCKINGSTDSACTION']);
    await screen.findByTestId('su');
    expect(screen.getByRole('button', { name: 'Correction' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Amendment' })).toBeDisabled();
    expect(screen.queryByRole('link', { name: 'SU History' })).not.toBeInTheDocument();
    expect(within(screen.getByTestId('comment')).queryByRole('link')).not.toBeInTheDocument();
  });

  it('opens RESULTS506 Additional Standards as a modal for an SU that has them', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards?suId=101');
    await screen.findByTestId('su');
    expect(screen.getByTestId('fsp')).toHaveTextContent('7');
    await userEvent.click(within(screen.getByTestId('additional-yn')).getByRole('button'));
    expect(screen.getByText('RESULTS506 - Additional Standards')).toBeInTheDocument();
    expect(screen.getByTestId('additional-standards')).toHaveTextContent('Retain wildlife trees.');
    const dialog = screen.getByText('RESULTS506 - Additional Standards').closest('.cds--modal');
    expect(dialog).toHaveClass('is-visible');
    await userEvent.click(within(dialog as HTMLElement).getByText('Close', { selector: 'button' }));
    expect(dialog).not.toHaveClass('is-visible');
  });

  it('the Comment link opens the SU comments, with Back to this SU', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(within(screen.getByTestId('comment')).getByRole('link'));
    expect(
      await screen.findByText(
        /comments of 100 back to \/openings\/42\/stocking-standards\?suId=100 no-milestone/,
      ),
    ).toBeInTheDocument();
  });

  it('routes amendment/* and edit/* to the 312 and 311 tabs', () => {
    renderTab('/openings/42/stocking-standards/amendment?suId=100');
    expect(screen.getByText('312 amendment')).toBeInTheDocument();
  });

  it('SU History opens RESULTS313, and Details opens RESULTS314', async () => {
    getStockingStandards.mockResolvedValue(screenOf(TWO));
    getStdsHistory.mockResolvedValue([
      {
        stockingEventHistoryId: 20,
        amendmentNumber: '2',
        amendEventTimestamp: '2020-01-02 01:30 PM',
        actionDescription: 'Opening Amended',
        suCount: '2',
        totalNar: '25',
        esfSubmissionId: '',
        submittedBy: 'IDIR\\A',
        approvedBy: 'IDIR\\B',
        approveDate: '2020-01-05',
      },
    ]);
    getStdsHistoryDetail.mockResolvedValue({
      suIds: [],
      base: null,
      compare: null,
      baseUnit: null,
      compareUnit: null,
    });
    renderTab('/openings/42/stocking-standards');
    await screen.findByTestId('su');
    await userEvent.click(screen.getByRole('link', { name: 'SU History' }));
    expect(
      await screen.findByRole('heading', { name: 'Stocking Standards History' }),
    ).toBeInTheDocument();
    expect(screen.getByText('Opening Amended')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Details' }));
    expect(
      await screen.findByRole('heading', { name: 'Stocking Standard History Details' }),
    ).toBeInTheDocument();
    expect(getStdsHistoryDetail).toHaveBeenCalledWith(42, '20', null);
  });

  it('RESULTS313 without its entry grant is refused', () => {
    renderTab('/openings/42/stocking-standards/history', ['RESULTS310STOCKINGSTDSACTION']);
    expect(screen.getByText('Not authorized')).toBeInTheDocument();
    expect(getStdsHistory).not.toHaveBeenCalled();
  });
});
