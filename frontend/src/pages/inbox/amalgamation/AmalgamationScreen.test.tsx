import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import type { AmalgamationView } from './amalgamationApi';
import AmalgamationScreen, {
  APPROVE_CONFIRM,
  DETAILS_ACTION,
  SP_MAP_ACTION,
} from './AmalgamationScreen';

const getAmalgamation = vi.fn();
const approveAmalgamation = vi.fn();
const rejectAmalgamation = vi.fn();
const preApproveAmalgamation = vi.fn();

vi.mock('./amalgamationApi', () => ({
  getAmalgamation: (...a: unknown[]) => getAmalgamation(...a),
  approveAmalgamation: (...a: unknown[]) => approveAmalgamation(...a),
  rejectAmalgamation: (...a: unknown[]) => rejectAmalgamation(...a),
  preApproveAmalgamation: (...a: unknown[]) => preApproveAmalgamation(...a),
}));

const row = (openingId: number, primaryInd: string | null) => ({
  openingId,
  grossArea: '12.5',
  actHarvStartDt: '2020-01-02',
  phDeclaredDt: null,
  rgDeclaredDt: '2031-07',
  fgDeclaredDt: '15',
  primaryInd,
});

const view = (buttons: Partial<AmalgamationView['buttons']> = {}): AmalgamationView => ({
  amalgamationId: 55,
  newOpeningId: 900,
  submittedBy: 'IDIR\\SUB',
  submissionDate: '2024-01-02',
  xmlSubmission: 'N',
  orgUnitNo: 1817,
  orgUnitCode: 'DKA',
  orgUnitName: 'Kamloops',
  openingStatusCode: 'AMG',
  newOpening: row(900, null),
  amalgamatedOpenings: [row(1, 'Y'), row(2, 'N')],
  preApproval: null,
  buttons: { approveEnabled: true, notApproveEnabled: true, preApproveVisible: false, ...buttons },
});

const Inbox: FC = () => {
  const loc = useLocation();
  return (
    <div data-testid="inbox">
      {loc.pathname}|{(loc.state as { message?: string } | null)?.message ?? ''}
    </div>
  );
};

function renderScreen(actions: string[] = [DETAILS_ACTION]) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MeContext value={me}>
      <MemoryRouter initialEntries={['/inbox/amalgamations/55']}>
        <Routes>
          <Route path="/inbox/amalgamations/:amalgamationId" element={<AmalgamationScreen />} />
          <Route path="/inbox" element={<Inbox />} />
          <Route path="/maps/site-plan/:openingId" element={<p>site plan map</p>} />
        </Routes>
      </MemoryRouter>
    </MeContext>,
  );
}

describe('RESULTS210 Amalgamation', () => {
  beforeEach(() => {
    getAmalgamation.mockReset();
    approveAmalgamation.mockReset();
    rejectAmalgamation.mockReset();
    preApproveAmalgamation.mockReset();
  });

  it('shows the header, the new opening and the list with details links', async () => {
    getAmalgamation.mockResolvedValue(view());
    renderScreen();
    expect(await screen.findByTestId('submittedBy')).toHaveTextContent('IDIR\\SUB');
    expect(getAmalgamation).toHaveBeenCalledWith('55');
    expect(screen.getByTestId('district')).toHaveTextContent('DKA - Kamloops');
    const child = screen.getByTestId('opening-1');
    expect(within(child).getByText('Y')).toBeInTheDocument();
    expect(within(child).getByRole('link', { name: 'Details' })).toHaveAttribute(
      'href',
      '/openings/1/inquiry',
    );
    expect(
      within(screen.getByTestId('opening-900')).getByRole('link', { name: 'Details' }),
    ).toHaveAttribute('href', '/openings/900/inquiry');
    for (const b of screen.getAllByRole('button', { name: 'SP Map' })) expect(b).toBeDisabled();
  });

  it('SP Map opens the row opening in the RESULTS335 map with spMap and the 335 action', async () => {
    getAmalgamation.mockResolvedValue(view());
    renderScreen([DETAILS_ACTION, SP_MAP_ACTION, 'RESULTS335SPMAPACTION']);
    const child = await screen.findByTestId('opening-1');
    await userEvent.click(within(child).getByRole('button', { name: 'SP Map' }));
    expect(screen.getByText('site plan map')).toBeInTheDocument();
  });

  it('hides details links without the action', async () => {
    getAmalgamation.mockResolvedValue(view());
    renderScreen([]);
    await screen.findByTestId('submittedBy');
    expect(screen.queryByRole('link', { name: 'Details' })).not.toBeInTheDocument();
  });

  it('approves after the legacy confirmation and returns to the inbox with the message', async () => {
    getAmalgamation.mockResolvedValue(view());
    approveAmalgamation.mockResolvedValue({
      messages: [
        { kind: 'INFO', text: 'Amalgamation Approval succeeded.' },
        { kind: 'INFO', text: 'Save successful.' },
      ],
    });
    renderScreen();
    await userEvent.click(await screen.findByRole('button', { name: 'Approve' }));
    expect(screen.getByText(/contine\?/)).toBeInTheDocument();
    expect(APPROVE_CONFIRM).toContain('amalgamated and deleted');
    await userEvent.click(screen.getByRole('button', { name: 'OK' }));
    expect(await screen.findByTestId('inbox')).toHaveTextContent(
      '/inbox|Amalgamation Approval succeeded. Save successful.',
    );
    expect(approveAmalgamation).toHaveBeenCalledWith('55');
  });

  it('requires a reject reason and shows server rule errors', async () => {
    getAmalgamation.mockResolvedValue(view());
    rejectAmalgamation.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [{ key: 'k', severity: 'ERROR', message: 'Openings changed meanwhile.' }],
        422,
      ),
    );
    renderScreen();
    await userEvent.click(await screen.findByRole('button', { name: 'Not Approve' }));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(
      screen.getByText('Reject Reason field cannot be blank when rejecting.'),
    ).toBeInTheDocument();
    expect(rejectAmalgamation).not.toHaveBeenCalled();
    await userEvent.type(screen.getByRole('textbox', { name: 'Reject Reason' }), 'Too small');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Openings changed meanwhile.')).toBeInTheDocument();
    expect(rejectAmalgamation).toHaveBeenCalledWith('55', 'Too small');
  });

  it('shows Pre-Approve instead of Approve for a previewer and saves the comment', async () => {
    getAmalgamation.mockResolvedValue(
      view({ approveEnabled: false, preApproveVisible: true, notApproveEnabled: true }),
    );
    preApproveAmalgamation.mockResolvedValue({
      ...view({ approveEnabled: false, preApproveVisible: false }),
      preApproval: {
        resultsInboxPreviewId: 3,
        previewerUserid: 'IDIR\\P',
        datePreviewed: '2024-03-04',
        previewerComment: 'fine',
      },
    });
    renderScreen();
    await userEvent.click(await screen.findByRole('button', { name: 'Pre-Approve' }));
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument();
    await userEvent.type(screen.getByRole('textbox', { name: 'Comment' }), 'fine');
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(preApproveAmalgamation).toHaveBeenCalledWith('55', 'fine'));
    expect(await screen.findByText(/IDIR\\P 2024-03-04: fine/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Pre-Approve' })).not.toBeInTheDocument();
  });

  it('disables Approve without the right and hides decisions once no longer pending', async () => {
    getAmalgamation.mockResolvedValue(view({ approveEnabled: false, notApproveEnabled: false }));
    const { unmount } = renderScreen();
    expect(await screen.findByRole('button', { name: 'Approve' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Not Approve' })).toBeDisabled();
    unmount();
    getAmalgamation.mockResolvedValue({ ...view(), openingStatusCode: 'APP' });
    renderScreen();
    await screen.findByTestId('submittedBy');
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument();
  });

  it('goes back to the inbox', async () => {
    getAmalgamation.mockResolvedValue(view());
    renderScreen();
    await userEvent.click(await screen.findByRole('button', { name: 'Back' }));
    expect(await screen.findByTestId('inbox')).toHaveTextContent('/inbox|');
  });
});
