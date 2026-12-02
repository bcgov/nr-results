import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import type { RegimeView } from '@/pages/inbox/standards/standardsApi';

import StandardsProposalRoutes from './StandardsProposalRoutes';
import type * as ApiModule from './std505Api';
import type { Std505Buttons, Std505Screen, Std205Review } from './std505Api';
import { headerForm, headerRequest, setObligation, tabEnabled } from './std505Model';
import { DELETE_TEXT, inUseText } from './std505Texts';

const api = {
  getNewRegime: vi.fn(),
  getRegime: vi.fn(),
  saveRegime: vi.fn(),
  copyRegime: vi.fn(),
  submitRegime: vi.fn(),
  deleteRegime: vi.fn(),
  saveLayer: vi.fn(),
  convertLayers: vi.fn(),
  saveSpecies: vi.fn(),
  getReview: vi.fn(),
  saveReviewDates: vi.fn(),
  copyFromReview: vi.fn(),
};

vi.mock('./std505Api', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getNewRegime: (...a: unknown[]) => api.getNewRegime(...a),
  getRegime: (...a: unknown[]) => api.getRegime(...a),
  saveRegime: (...a: unknown[]) => api.saveRegime(...a),
  copyRegime: (...a: unknown[]) => api.copyRegime(...a),
  submitRegime: (...a: unknown[]) => api.submitRegime(...a),
  deleteRegime: (...a: unknown[]) => api.deleteRegime(...a),
  saveLayer: (...a: unknown[]) => api.saveLayer(...a),
  convertLayers: (...a: unknown[]) => api.convertLayers(...a),
  saveSpecies: (...a: unknown[]) => api.saveSpecies(...a),
  getReview: (...a: unknown[]) => api.getReview(...a),
  saveReviewDates: (...a: unknown[]) => api.saveReviewDates(...a),
  copyFromReview: (...a: unknown[]) => api.copyFromReview(...a),
}));

const suggestClients = vi.fn();
vi.mock('@/services/clientSearch', () => ({
  suggestClients: (...a: unknown[]) => suggestClients(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const BUTTONS: Std505Buttons = {
  save: true,
  selection: true,
  client: false,
  layerSpecies: true,
  deleteLayer: true,
  copyLayers: false,
  copy: true,
  submit: true,
  delete: true,
  defaultIndEditable: false,
  effectiveDisabled: false,
};

const regime = (status = 'DFT'): RegimeView => ({
  header: {
    standardsRegimeId: 5,
    fspIdList: '',
    standardsRegimeName: 'My regime',
    standardsObjective: '',
    regulationCode: '',
    regulationDescription: '',
    geographicDescription: '',
    standardsRegimeStatusCode: status,
    statusDescription: 'Draft',
    effectiveDate: '',
    expiryDate: '',
    regenObligationInd: 'Y',
    regenDelayOffsetYrs: '3',
    freeGrowingEarlyOffsetYrs: '',
    freeGrowingLateOffsetYrs: '10',
    noRegenEarlyOffsetYrs: '',
    noRegenLateOffsetYrs: '',
    additionalStandards: '',
    rejectNote: 'fix it',
    submittedByUserId: '',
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
  layers: { singleId: 1, layer1Id: null, layer2Id: null, layer3Id: null, layer4Id: null },
  layerSelected: 'I',
  layer: {
    standardsRegimeLayerId: 1,
    stockingLayerCode: 'I',
    targetStocking: '1200',
    minHorizontalDistance: '',
    minPrefStockingStandard: '',
    minStockingStandard: '',
    residualBasalArea: '',
    minPostSpacing: '',
    maxPostSpacing: '',
    maxConifer: '',
    hghtRelativeToComp: '',
    treeSizeUnitCode: '',
    revisionCount: 2,
  },
  preferred: [],
  acceptable: [],
});

const OPTIONS = [
  { code: '10', description: 'DCK - Chilliwack', effectiveDate: null, expiryDate: null },
  { code: '20', description: 'DKA - Kamloops', effectiveDate: null, expiryDate: null },
];

const existing = (over: Partial<Std505Screen> = {}, buttons: Partial<Std505Buttons> = {}) => ({
  regime: regime(),
  usedBySsu: '0',
  buttons: { ...BUTTONS, ...buttons },
  orgUnitOptions: OPTIONS,
  defaults: null,
  ...over,
});

const NEW: Std505Screen = {
  regime: null,
  usedBySsu: '0',
  buttons: { ...BUTTONS, copy: false, submit: false, delete: false },
  orgUnitOptions: OPTIONS,
  defaults: { regenObligationInd: 'Y', clients: [], orgUnitNos: [10] },
};

const Where = () => {
  const l = useLocation();
  return <div data-testid="where">{`${l.pathname}|${JSON.stringify(l.state)}`}</div>;
};

const renderAt = (path: string, can: (a: string) => boolean = () => true) => {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can,
    reload: () => undefined,
  };
  return render(
    <NotificationProvider>
      <MeContext.Provider value={me}>
        <MemoryRouter initialEntries={[{ pathname: path, state: { from: 'admin' } }]}>
          <Routes>
            <Route path="/standards/*" element={<StandardsProposalRoutes />} />
            <Route path="*" element={<Where />} />
          </Routes>
          <Where />
        </MemoryRouter>
      </MeContext.Provider>
    </NotificationProvider>,
  );
};

beforeEach(() => {
  Object.values(api).forEach((f) => f.mockReset());
});

describe('std505Model', () => {
  it('replays clearObligationFields1/2', () => {
    const f = headerForm(existing());
    const n = setObligation(f, 'N');
    expect(n.regenDelayOffsetYrs).toBe('');
    expect(n.noRegenEarlyOffsetYrs).toBe('1');
    expect(n.noRegenLateOffsetYrs).toBe('2');
    const y = setObligation(n, 'Y');
    expect(y.noRegenLateOffsetYrs).toBe('');
  });

  it('defaults a new regime to the offered org unit only', () => {
    expect(headerForm(NEW).orgUnitNos).toEqual([10]);
    expect(headerForm({ ...NEW, orgUnitOptions: [] }).orgUnitNos).toEqual([]);
    expect(headerRequest(headerForm(NEW), null).revisionCount).toBeNull();
  });

  it('offers Single on a regime without layers and layers 4-1 once multi', () => {
    expect(tabEnabled(null, 'I')).toBe(true);
    expect(tabEnabled(null, '4')).toBe(false);
    const multi = {
      ...regime(),
      layers: { singleId: null, layer1Id: 1, layer2Id: 2, layer3Id: 3, layer4Id: 4 },
    };
    expect(tabEnabled(multi, 'I')).toBe(false);
    expect(tabEnabled(multi, '2')).toBe(true);
  });
});

describe('RESULTS505 Standards Proposal', () => {
  it('adds a new regime with the defaults and opens it', async () => {
    api.getNewRegime.mockResolvedValue(NEW);
    api.getRegime.mockResolvedValue(existing());
    // New regimes have no Copy / Submit / Delete (nor attachments, BGC, layers).
    api.saveRegime.mockResolvedValue({ messages: ['Save successful.'], screen: existing() });
    renderAt('/standards/new');
    await userEvent.type(await screen.findByLabelText('Name'), 'New regime');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(api.saveRegime).toHaveBeenCalled());
    const [id, req] = api.saveRegime.mock.calls[0] as [number | null, ApiModule.HeaderRequest];
    expect(id).toBeNull();
    expect(req.standardsRegimeName).toBe('New regime');
    expect(req.orgUnitNos).toEqual([10]);
    expect(req.revisionCount).toBeNull();
    // The saved regime opens on its own URL with the confirmation.
    await waitFor(() =>
      expect(screen.getAllByTestId('where')[0]).toHaveTextContent(
        '/standards/5|{"from":"admin","messages":["Save successful."]}',
      ),
    );
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
  });

  it('moves org units between the lists', async () => {
    api.getRegime.mockResolvedValue(existing());
    api.saveRegime.mockResolvedValue({ messages: [], screen: existing() });
    renderAt('/standards/5');
    await userEvent.selectOptions(await screen.findByLabelText('Org Unit(s)'), ['20']);
    await userEvent.click(screen.getByRole('button', { name: '>' }));
    await userEvent.click(screen.getAllByRole('button', { name: 'Save' })[0]);
    await waitFor(() => expect(api.saveRegime).toHaveBeenCalled());
    expect((api.saveRegime.mock.calls[0] as [number, ApiModule.HeaderRequest])[1]).toMatchObject({
      orgUnitNos: [10, 20],
      revisionCount: 3,
    });
  });

  it('adds a client picked in the type-ahead to the selected clients', async () => {
    suggestClients.mockResolvedValue([
      {
        clientNumber: '00012345',
        clientAcronym: null,
        displayClientNumber: '00012345',
        clientName: 'ACME',
        legalFirstName: null,
        legalMiddleName: null,
        displayName: 'ACME',
        clientLocnCode: '00',
        clientLocnName: null,
        city: null,
        clientStatusCode: 'ACT',
      },
    ]);
    api.getRegime.mockResolvedValue(existing({}, { client: true }));
    api.saveRegime.mockResolvedValue({ messages: [], screen: existing() });
    renderAt('/standards/5');
    const box = await screen.findByRole('combobox', { name: 'Client(s)' });
    await userEvent.type(box, 'acm');
    await userEvent.click(await screen.findByText('00012345 — ACME'));
    await userEvent.click(screen.getByRole('button', { name: 'Select Client' }));
    expect(screen.getByRole('option', { name: 'ACME' })).toBeInTheDocument();
    // The box is emptied for the next client.
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client(s)' })).toHaveValue(''),
    );
    await userEvent.click(screen.getAllByRole('button', { name: 'Save' })[0]);
    await waitFor(() => expect(api.saveRegime).toHaveBeenCalled());
    expect((api.saveRegime.mock.calls[0] as [number, ApiModule.HeaderRequest])[1]).toMatchObject({
      clientNumbers: ['00012345'],
    });
  });

  it('disables the buttons the server disables', async () => {
    api.getRegime.mockResolvedValue(
      existing({}, { submit: false, delete: false, selection: false }),
    );
    renderAt('/standards/5');
    expect(await screen.findByRole('button', { name: 'Submit' })).toBeDisabled();
    const deletes = screen.getAllByRole('button', { name: 'Delete' });
    expect(deletes[deletes.length - 1]).toBeDisabled();
    expect(screen.getByRole('button', { name: '>>' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Copy' })).toBeEnabled();
  });

  it('submits with the regime revision', async () => {
    api.getRegime.mockResolvedValue(existing());
    api.submitRegime.mockResolvedValue({
      messages: ['Submit successful.'],
      screen: existing({ regime: regime('SUB') }, { submit: false }),
    });
    renderAt('/standards/5');
    await userEvent.click(await screen.findByRole('button', { name: 'Submit' }));
    await waitFor(() => expect(api.submitRegime).toHaveBeenCalledWith(5, 3));
    expect(await screen.findByText('Submit successful.')).toBeInTheDocument();
  });

  it('asks before changing a regime used by stocking standards (legacy popup was broken)', async () => {
    api.getRegime.mockResolvedValue(existing({ usedBySsu: '2' }));
    api.saveLayer.mockResolvedValue({ messages: ['Save successful.'], screen: existing() });
    renderAt('/standards/5');
    const target = await screen.findByLabelText('Target (Well Spaced Trees/ha)');
    await userEvent.clear(target);
    await userEvent.type(target, '1500');
    // The second Save is the layer's.
    await userEvent.click(screen.getAllByRole('button', { name: 'Save' })[3]);
    expect(screen.getByText(inUseText('2')[1])).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() =>
      expect(api.saveLayer).toHaveBeenCalledWith(
        5,
        'I',
        expect.objectContaining({
          targetStocking: '1500',
          revisionCount: 2,
          standardsRevisionCount: 3,
        }),
      ),
    );
  });

  it('confirms Delete and resets to a new regime', async () => {
    api.getRegime.mockResolvedValue(existing());
    api.getNewRegime.mockResolvedValue(NEW);
    api.deleteRegime.mockResolvedValue({ messages: ['Delete successful.'], screen: NEW });
    renderAt('/standards/5');
    const buttons = await screen.findAllByRole('button', { name: 'Delete' });
    await userEvent.click(buttons[buttons.length - 1]);
    expect(screen.getByText(DELETE_TEXT)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(api.deleteRegime).toHaveBeenCalledWith(5, 3));
    await waitFor(() =>
      expect(screen.getAllByTestId('where')[0]).toHaveTextContent('/standards/new'),
    );
  });

  it('copies and opens the copy', async () => {
    api.getRegime.mockResolvedValue(existing());
    api.copyRegime.mockResolvedValue({
      standardsRegimeId: 88,
      messages: ['Copy successful.'],
      screen: existing(),
    });
    renderAt('/standards/5');
    await userEvent.click(await screen.findByRole('button', { name: 'Copy' }));
    await waitFor(() =>
      expect(screen.getAllByTestId('where')[0]).toHaveTextContent('/standards/88'),
    );
    expect(api.getRegime).toHaveBeenCalledWith(88, undefined);
  });

  it('goes back to where it was opened from', async () => {
    api.getRegime.mockResolvedValue(existing());
    renderAt('/standards/5');
    await screen.findByDisplayValue('My regime');
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    expect(screen.getAllByTestId('where')[0]).toHaveTextContent('/admin/standards');
  });
});

const review = (buttons: Partial<Std205Review['buttons']> = {}): Std205Review => ({
  regime: { ...regime('APP'), header: { ...regime('APP').header, effectiveDate: '2026-01-01' } },
  buttons: { copyEnabled: true, saveEnabled: true, editEnabled: false, addNew: true, ...buttons },
});

describe('RESULTS205 from RESULTS501', () => {
  it('saves the edited dates', async () => {
    api.getReview.mockResolvedValue(review());
    api.saveReviewDates.mockResolvedValue({ messages: ['Save successful.'], screen: review() });
    renderAt('/standards/5/review');
    await userEvent.type(await screen.findByLabelText('Expiry (YYYY-MM-DD)'), '2030-12-31');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(api.saveReviewDates).toHaveBeenCalledWith(5, {
        effectiveDate: '2026-01-01',
        expiryDate: '2030-12-31',
        revisionCount: 3,
      }),
    );
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
  });

  it('copies into RESULTS505', async () => {
    api.getReview.mockResolvedValue(review());
    api.copyFromReview.mockResolvedValue({
      standardsRegimeId: 88,
      messages: [],
      screen: existing(),
    });
    api.getRegime.mockResolvedValue(existing());
    renderAt('/standards/5/review');
    await userEvent.click(await screen.findByRole('button', { name: 'Copy' }));
    await waitFor(() => expect(api.copyFromReview).toHaveBeenCalledWith(5));
    await waitFor(() => expect(api.getRegime).toHaveBeenCalledWith(88, undefined));
  });

  it('shows Edit only with its grant, enabled for sysadmin', async () => {
    api.getReview.mockResolvedValue(review({ saveEnabled: false, copyEnabled: false }));
    renderAt('/standards/5/review', (a) => !a.endsWith('/Edit'));
    expect(await screen.findByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Copy' })).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add New' })).toBeEnabled();
  });
});
