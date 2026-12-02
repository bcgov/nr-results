import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import type * as ClientSearchModule from '@/services/clientSearch';
import { MeContext, type MeContextShape } from '@/context/me/MeContext';

import type * as InboxApi from './inboxApi';
import type { InboxRow, InboxRowActions } from './inboxApi';
import InboxSearchScreen, { detailsPath } from './InboxSearchScreen';
import { ACCEPT_TEXT, APPROVE_AMENDMENT_TEXT } from './InboxModals';

const searchInbox = vi.fn();
const runInboxAction = vi.fn();
const rejectInboxItem = vi.fn();
const preApproveInboxItem = vi.fn();
const approveSelected = vi.fn();
const getPreviewComment = vi.fn();
const suggestClients = vi.fn();
vi.mock('@/services/clientSearch', async (orig) => ({
  ...(await orig<typeof ClientSearchModule>()),
  suggestClients: (...a: unknown[]) => suggestClients(...a),
}));

const client = (clientNumber: string, name: string, clientLocnCode: string) => ({
  clientNumber,
  clientAcronym: null,
  displayClientNumber: clientNumber,
  clientName: name,
  legalFirstName: null,
  legalMiddleName: null,
  displayName: name,
  clientLocnCode,
  clientLocnName: null,
  city: null,
  clientStatusCode: 'ACT',
});

vi.mock('./inboxApi', async (orig) => ({
  ...(await orig<typeof InboxApi>()),
  getInboxDefaults: vi.fn(async () => ({
    orgUnitNo: '1817',
    clientNumber: '',
    clientName: '',
    sortBy: 'T',
    clientLocked: false,
  })),
  searchInbox: (...a: unknown[]) => searchInbox(...a),
  runInboxAction: (...a: unknown[]) => runInboxAction(...a),
  rejectInboxItem: (...a: unknown[]) => rejectInboxItem(...a),
  preApproveInboxItem: (...a: unknown[]) => preApproveInboxItem(...a),
  approveSelected: (...a: unknown[]) => approveSelected(...a),
  getPreviewComment: (...a: unknown[]) => getPreviewComment(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

vi.mock('./standards', () => ({ StandardsPickerModal: () => null }));
vi.mock('./standards/StandardsProposalScreen', () => ({ default: () => null }));
vi.mock('./amalgamation/AmalgamationScreen', () => ({ default: () => null }));

const NONE: InboxRowActions = {
  submitVisible: false,
  submitEnabled: false,
  acceptVisible: false,
  acceptEnabled: false,
  approveVisible: false,
  approveEnabled: false,
  preApproveVisible: false,
  preApproveEnabled: false,
  notApproveVisible: false,
  notApproveEnabled: false,
  deleteVisible: false,
  deleteEnabled: false,
  approveCheckboxVisible: false,
  approveCheckboxEnabled: false,
  detailsEnabled: true,
  historyEnabled: true,
};

function row(over: Partial<InboxRow>): InboxRow {
  return {
    adminDistrictNo: '1817',
    inboxType: 'Amendment',
    clientDesc: '00012345 00',
    openingId: 42,
    amendmentNumber: 2,
    reliefApplicationId: null,
    amalgamationId: null,
    ripId: '',
    previewCommentInd: 'No',
    licence: 'A1',
    cp: '',
    tm: '',
    cb: '1',
    status: 'SUB',
    submit: '2026-01-02',
    standardsId: '77',
    multiSsuInd: 'N',
    openingNumber: '',
    submittedByUserid: 'BCEID\\L',
    opRevisionCount: 5,
    actions: NONE,
    ...over,
  };
}

const result = (rows: InboxRow[], bulk = false) => ({
  rows,
  bulkApproveVisible: bulk,
  approveSelectedEnabled: true,
  clientName: '',
  messages: [],
});

function renderScreen(state?: unknown) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: () => true,
    reload: () => undefined,
  };
  return render(
    <MemoryRouter initialEntries={[{ pathname: '/inbox', state }]}>
      <MeContext.Provider value={me}>
        <Routes>
          <Route path="/inbox" element={<InboxSearchScreen />} />
          <Route path="*" element={<p>elsewhere</p>} />
        </Routes>
      </MeContext.Provider>
    </MemoryRouter>,
  );
}

describe('RESULTS201 Inbox Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    [searchInbox, runInboxAction, rejectInboxItem, preApproveInboxItem, approveSelected].forEach(
      (f) => f.mockReset(),
    );
    runInboxAction.mockResolvedValue({
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
      items: [],
    });
  });

  it('shows the message handed back by 205 / 210', () => {
    renderScreen({ message: 'Amalgamation approved.' });
    expect(screen.getByText('Amalgamation approved.')).toBeInTheDocument();
  });

  it('searches with the defaulted org unit and lists the rows', async () => {
    searchInbox.mockResolvedValue(result([row({})]));
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(screen.getByText('1 rows returned')).toBeInTheDocument());
    expect(searchInbox.mock.calls[0][0]).toMatchObject({
      orgUnitNo: '1817',
      sortBy: 'T',
      preapproved: false,
    });
  });

  it('searches by the client and location picked in the Client type-ahead', async () => {
    suggestClients.mockResolvedValue([client('00012345', 'ACME FOREST', '01')]);
    searchInbox.mockResolvedValue(result([]));
    renderScreen();
    const box = screen.getByRole('combobox', { name: 'Client' });
    await userEvent.type(box, 'acm');
    await userEvent.click(await screen.findByText('00012345 01 — ACME FOREST'));
    expect(box).toHaveValue('00012345 01 — ACME FOREST');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(searchInbox).toHaveBeenCalled());
    expect(searchInbox.mock.calls[0][0]).toMatchObject({
      clientNumber: '00012345',
      clientLocnCode: '01',
    });
  });

  it('Accept confirms with the legacy text and posts Accept (legacy posted Approve)', async () => {
    searchInbox.mockResolvedValue(
      result([
        row({
          inboxType: 'Opening',
          status: 'DFT',
          actions: { ...NONE, acceptVisible: true, acceptEnabled: true },
        }),
      ]),
    );
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Accept' }));
    expect(screen.getByText(ACCEPT_TEXT)).toBeInTheDocument();
    const dialog = screen.getByRole('dialog', { name: /Accept Confirmation/ });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Accept' }));
    await waitFor(() =>
      expect(runInboxAction).toHaveBeenCalledWith(
        'accept',
        expect.objectContaining({
          inboxType: 'Opening',
          openingId: 42,
          opRevisionCount: 5,
        }),
      ),
    );
    await waitFor(() => expect(screen.getByText('Save successful.')).toBeInTheDocument());
    expect(searchInbox).toHaveBeenCalledTimes(2);
  });

  it('Approve of an amendment asks first', async () => {
    searchInbox.mockResolvedValue(
      result([row({ actions: { ...NONE, approveVisible: true, approveEnabled: true } })]),
    );
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Approve' }));
    expect(screen.getByText(APPROVE_AMENDMENT_TEXT)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(runInboxAction).toHaveBeenCalledWith('approve', expect.anything()));
  });

  it('Submit of a DFT Standards row runs RESULTS_505 SUBMIT', async () => {
    searchInbox.mockResolvedValue(
      result([
        row({
          inboxType: 'Standards',
          openingId: null,
          status: 'DFT',
          actions: { ...NONE, submitVisible: true, submitEnabled: true },
        }),
      ]),
    );
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Submit' }));
    await waitFor(() => expect(runInboxAction).toHaveBeenCalledWith('submit', expect.anything()));
  });

  it('Not Approve needs a reason', async () => {
    rejectInboxItem.mockResolvedValue({ messages: [], items: [] });
    searchInbox.mockResolvedValue(
      result([row({ actions: { ...NONE, notApproveVisible: true, notApproveEnabled: true } })]),
    );
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Not Approve' }));
    const save = screen.getByRole('button', { name: 'Save' });
    expect(save).toBeDisabled();
    await userEvent.type(screen.getByLabelText('Reason'), 'redo the layers');
    await userEvent.click(save);
    await waitFor(() =>
      expect(rejectInboxItem).toHaveBeenCalledWith(
        expect.objectContaining({ openingId: 42 }),
        'redo the layers',
      ),
    );
  });

  it('Pre-Approve works for the first row too (legacy ReferenceError)', async () => {
    preApproveInboxItem.mockResolvedValue({ messages: [], items: [] });
    searchInbox.mockResolvedValue(
      result([row({ actions: { ...NONE, preApproveVisible: true, preApproveEnabled: true } })]),
    );
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Pre-Approve' }));
    await userEvent.type(screen.getByLabelText('Comment'), 'ok');
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(preApproveInboxItem).toHaveBeenCalledWith(expect.anything(), 'ok'));
  });

  it('bulk mode: Select All then Approve Selected sends the checked rows', async () => {
    approveSelected.mockResolvedValue({ messages: [], items: [] });
    const box = { ...NONE, approveCheckboxVisible: true, approveCheckboxEnabled: true };
    searchInbox.mockResolvedValue(
      result(
        [
          row({ actions: box }),
          row({ openingId: 43, actions: box }),
          row({ status: 'AMD', openingId: 44 }),
        ],
        true,
      ),
    );
    renderScreen();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Select All' }));
    await userEvent.click(screen.getByRole('button', { name: 'Approve Selected' }));
    await waitFor(() => expect(approveSelected).toHaveBeenCalled());
    expect(approveSelected.mock.calls[0][0].map((i: { openingId: number }) => i.openingId)).toEqual(
      [42, 43],
    );
  });

  it('routes Details by type', () => {
    expect(detailsPath(row({}))).toBe('/openings/42/stocking-standards');
    expect(detailsPath(row({ inboxType: 'Opening', status: 'DFT' }))).toBe('/openings/42/inquiry');
    expect(detailsPath(row({ inboxType: 'Amalgamate', amalgamationId: 9 }))).toBe(
      '/inbox/amalgamations/9',
    );
    expect(detailsPath(row({ inboxType: 'Relief', reliefApplicationId: 6 }))).toBe(
      '/submission/frpa-108?openingId=42&applicationId=6',
    );
    expect(detailsPath(row({ inboxType: 'Standards', openingId: null }))).toBe(
      '/inbox/standards/77',
    );
    expect(detailsPath(row({ inboxType: 'Standards', status: 'DFT' }))).toBe('/standards/77');
    expect(detailsPath(row({ inboxType: 'Standards', status: 'APP' }))).toBeNull();
  });
});
