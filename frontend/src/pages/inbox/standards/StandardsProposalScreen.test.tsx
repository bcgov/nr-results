import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import StandardsProposalScreen, { PRE_APPROVE_TEXT, tabEnabled } from './StandardsProposalScreen';
import { StandardsPickerModal } from './StandardsPickerModal';
import type * as ApiModule from './standardsApi';
import type { Std205Buttons, Std205Screen } from './standardsApi';

const getProposal = vi.fn();
const approveProposal = vi.fn();
const notApproveProposal = vi.fn();
const preApproveProposal = vi.fn();
const getOpeningStandards = vi.fn();

vi.mock('./standardsApi', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getProposal: (...a: unknown[]) => getProposal(...a),
  approveProposal: (...a: unknown[]) => approveProposal(...a),
  notApproveProposal: (...a: unknown[]) => notApproveProposal(...a),
  preApproveProposal: (...a: unknown[]) => preApproveProposal(...a),
  getOpeningStandards: (...a: unknown[]) => getOpeningStandards(...a),
}));

const BUTTONS: Std205Buttons = {
  approveVisible: true,
  approveEnabled: true,
  preApproveVisible: false,
  notApproveEnabled: true,
  datesEditable: true,
  rejectNoteEditable: true,
};

const proposal = (buttons: Partial<Std205Buttons> = {}, layerSelected = '4'): Std205Screen => ({
  regime: {
    header: {
      standardsRegimeId: 5,
      fspIdList: '',
      standardsRegimeName: 'My regime',
      standardsObjective: '',
      regulationCode: '',
      regulationDescription: '',
      geographicDescription: '',
      standardsRegimeStatusCode: 'SUB',
      statusDescription: 'Submitted',
      effectiveDate: '2026-01-01',
      expiryDate: '',
      regenObligationInd: 'Y',
      regenDelayOffsetYrs: '3',
      freeGrowingEarlyOffsetYrs: '',
      freeGrowingLateOffsetYrs: '',
      noRegenEarlyOffsetYrs: '',
      noRegenLateOffsetYrs: '',
      additionalStandards: '',
      rejectNote: '',
      submittedByUserId: 'IDIR\\SUB',
      ripId: '',
      mofDefaultStandardInd: 'N',
      updateUserId: '',
      revisionCount: 3,
    },
    fspLinks: [],
    orgUnits: [{ orgUnitNo: 10, orgUnitCode: 'DCK', orgUnitName: 'Chilliwack' }],
    clients: [],
    attachments: [],
    bgcZones: [],
    layers: { singleId: null, layer1Id: 1, layer2Id: 2, layer3Id: 3, layer4Id: 4 },
    layerSelected,
    layer: {
      standardsRegimeLayerId: 4,
      stockingLayerCode: layerSelected,
      targetStocking: '1200',
      minHorizontalDistance: '2.0',
      minPrefStockingStandard: '',
      minStockingStandard: '',
      residualBasalArea: '',
      minPostSpacing: '',
      maxPostSpacing: '',
      maxConifer: '',
      hghtRelativeToComp: '',
      treeSizeUnitCode: '',
      revisionCount: 1,
    },
    preferred: [
      {
        silvTreeSpeciesCode: 'FD',
        speciesDescription: 'FD - DOUGLAS-FIR',
        minHeight: '1.5',
        revisionCount: 1,
      },
    ],
    acceptable: [],
  },
  buttons: { ...BUTTONS, ...buttons },
  preApproval: null,
});

const Inbox = () => {
  const l = useLocation();
  return <div data-testid="inbox">{(l.state as { message?: string } | null)?.message}</div>;
};

const renderScreen = () =>
  render(
    <NotificationProvider>
      <MemoryRouter initialEntries={['/inbox/standards/5']}>
        <Routes>
          <Route path="/inbox/standards/:regimeId" element={<StandardsProposalScreen />} />
          <Route path="/inbox" element={<Inbox />} />
        </Routes>
      </MemoryRouter>
    </NotificationProvider>,
  );

beforeEach(() => {
  vi.clearAllMocks();
});

describe('RESULTS205 Standards Proposal', () => {
  it('shows the regime and approves with the edited dates, then returns to the inbox', async () => {
    getProposal.mockResolvedValue(proposal());
    approveProposal.mockResolvedValue({ messages: ['Save successful.'], screen: proposal() });
    renderScreen();
    expect(await screen.findByText('My regime')).toBeInTheDocument();
    expect(screen.getByText('FD - DOUGLAS-FIR')).toBeInTheDocument();
    const expiry = screen.getByLabelText('Expiry (YYYY-MM-DD)');
    await userEvent.type(expiry, '2030-12-31');
    await userEvent.click(screen.getByRole('button', { name: 'Approve' }));
    expect(approveProposal).toHaveBeenCalledWith(5, {
      effectiveDate: '2026-01-01',
      expiryDate: '2030-12-31',
      rejectNote: '',
      revisionCount: 3,
    });
    expect(await screen.findByTestId('inbox')).toHaveTextContent('Save successful.');
  });

  it('shows the legacy rule message when Not Approve has no note', async () => {
    getProposal.mockResolvedValue(proposal());
    notApproveProposal.mockRejectedValue(
      new ApiRuleFailure(
        'Rejection Note is mandatory.',
        [
          {
            key: 'sil.error.usr.required',
            severity: 'ERROR',
            field: 'rejectNote',
            message: 'Rejection Note is mandatory.',
          },
        ],
        422,
      ),
    );
    renderScreen();
    await userEvent.click(await screen.findByRole('button', { name: 'Not Approve' }));
    expect((await screen.findAllByText('Rejection Note is mandatory.')).length).toBeGreaterThan(0);
  });

  it('disables Approve and hides Pre-Approve per the server state', async () => {
    getProposal.mockResolvedValue(proposal({ approveEnabled: false, notApproveEnabled: false }));
    renderScreen();
    expect(await screen.findByRole('button', { name: 'Approve' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Not Approve' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Pre-Approve' })).not.toBeInTheDocument();
  });

  it('pre-approves with a comment through a modal (legacy showModalDialog was broken)', async () => {
    getProposal.mockResolvedValue(proposal({ approveVisible: false, preApproveVisible: true }));
    preApproveProposal.mockResolvedValue({
      messages: [],
      screen: proposal({ approveVisible: false }),
    });
    renderScreen();
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Pre-Approve' }));
    expect(screen.getByText(PRE_APPROVE_TEXT)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Comment'), 'ok by me');
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(preApproveProposal).toHaveBeenCalledWith(5, 'ok by me'));
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Pre-Approve' })).not.toBeInTheDocument(),
    );
  });

  it('switches layer tabs by re-reading the layer', async () => {
    getProposal.mockResolvedValue(proposal());
    renderScreen();
    await userEvent.click(await screen.findByRole('tab', { name: 'Layer 2 - Pole' }));
    expect(getProposal).toHaveBeenLastCalledWith(5, '2');
  });

  it('enables only the Single tab for a single-layer regime', () => {
    const p = proposal();
    expect(tabEnabled(p.regime, 'I')).toBe(false);
    expect(tabEnabled(p.regime, '4')).toBe(true);
    const single = {
      ...p.regime,
      layers: { singleId: 9, layer1Id: null, layer2Id: null, layer3Id: null, layer4Id: null },
    };
    expect(tabEnabled(single, 'I')).toBe(true);
    expect(tabEnabled(single, '1')).toBe(false);
  });

  it('goes back to the inbox', async () => {
    getProposal.mockResolvedValue(proposal());
    renderScreen();
    await screen.findByText('My regime');
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    expect(await screen.findByTestId('inbox')).toBeInTheDocument();
  });
});

describe('RESULTS206 StandardsPickerModal', () => {
  it('lists the SUs and selects a regime', async () => {
    getOpeningStandards.mockResolvedValue({
      openingId: 42,
      rows: [{ standardsUnitId: 1, standardsRegimeId: 77 }],
      messages: [],
    });
    const onSelect = vi.fn();
    render(<StandardsPickerModal open openingId={42} onClose={vi.fn()} onSelect={onSelect} />);
    await userEvent.click(await screen.findByText('77'));
    expect(onSelect).toHaveBeenCalledWith(77);
    expect(getOpeningStandards).toHaveBeenCalledWith(42);
  });

  it('shows the empty state for an opening without SUs', async () => {
    getOpeningStandards.mockResolvedValue({
      openingId: 42,
      rows: [],
      messages: ['No records found.'],
    });
    render(<StandardsPickerModal open openingId={42} onClose={vi.fn()} />);
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(screen.getByText('This opening has no standards units.')).toBeInTheDocument();
  });
});
