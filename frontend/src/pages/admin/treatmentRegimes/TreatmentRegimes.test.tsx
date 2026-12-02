import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type { CodeEntry } from '@/services/codeLists';

import {
  baseOptions,
  methodOptions,
  objectiveOptions,
  parseTechMeth,
  techOptions,
} from './activityXref';
import * as Details from './TreatmentRegimeDetailsScreen';
import * as List from './TreatmentRegimeListScreen';
import TreatmentRegimeRoutes from './TreatmentRegimeRoutes';
import type * as ApiModule from './treatmentRegimeApi';
import { A530, A531, type Regime, type RegimeDetails } from './treatmentRegimeApi';

const listRegimes = vi.fn();
const saveRegime = vi.fn();
const deleteRegime = vi.fn();
const getRegimeDetails = vi.fn();
const recalculatePlanDates = vi.fn();
const copyRegime = vi.fn();
const saveRegimeActivity = vi.fn();
const getTombstone = vi.fn();

vi.mock('./treatmentRegimeApi', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  listRegimes: (...a: unknown[]) => listRegimes(...a),
  saveRegime: (...a: unknown[]) => saveRegime(...a),
  deleteRegime: (...a: unknown[]) => deleteRegime(...a),
  getRegimeDetails: (...a: unknown[]) => getRegimeDetails(...a),
  recalculatePlanDates: (...a: unknown[]) => recalculatePlanDates(...a),
  copyRegime: (...a: unknown[]) => copyRegime(...a),
  saveRegimeActivity: (...a: unknown[]) => saveRegimeActivity(...a),
}));

vi.mock('@/services/openingTombstone', () => ({
  getTombstone: (...a: unknown[]) => getTombstone(...a),
}));

const XREF: CodeEntry[] = [
  {
    code: 'PL;PL; ',
    description: 'PL - Planting;PL - Planting; ',
    effectiveDate: null,
    expiryDate: null,
  },
  {
    code: 'PL;PL;CA',
    description: 'PL - Planting;PL - Planting;CA - Cable',
    effectiveDate: null,
    expiryDate: null,
  },
  {
    code: 'SU; ;RESID',
    description: 'SU - Survey; ;RESID - Residual',
    effectiveDate: null,
    expiryDate: null,
  },
];
const OBJ: CodeEntry[] = [
  { code: 'PL;FG', description: 'PL;FG', effectiveDate: null, expiryDate: null },
  { code: 'SU;SI', description: 'SU;SI', effectiveDate: null, expiryDate: null },
];

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => ({
    entries:
      code === 'results.lookup.baseTechMethXref'
        ? XREF
        : code === 'results.lookup.silvBaseObjectiveXref'
          ? OBJ
          : [
              {
                code: '10',
                description: 'DCK - Chilliwack',
                effectiveDate: null,
                expiryDate: null,
              },
            ],
    loading: false,
    error: null,
  }),
}));

const regime = (id: number, hasActivityInd = 'N'): Regime => ({
  treatmentRegimeId: id,
  treatmentRegimeName: `Regime ${id}`,
  orgUnitNo: 10,
  bgcZoneCode: 'IDF',
  bgcSubzoneCode: 'dk',
  bgcVariant: '1',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
  hasActivityInd,
  revisionCount: 3,
});

const details = (over: Partial<RegimeDetails> = {}): RegimeDetails => ({
  treatmentRegimeId: 5,
  treatmentRegimeName: 'Regime 5',
  orgUnitNo: 10,
  orgUnitDesc: 'DCK - Chilliwack',
  bgcZoneCode: 'IDF',
  bgcSubzoneCode: 'dk',
  bgcVariant: '',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
  revisionCount: 1,
  openingId: null,
  disturbanceStartDate: '',
  disturbanceCompletionDate: '',
  overrideActivationDate: '',
  activities: [
    {
      treatmentRegimeActivityId: 7,
      treatmentRegimeId: 5,
      activityStartOffsetYears: 2,
      silvBaseCode: 'PL',
      silvTechniqueCode: 'PL',
      silvMethodCode: 'CA',
      silvObjectiveCode1: 'FG',
      silvObjectiveCode2: '',
      silvObjectiveCode3: '',
      revisionCount: 1,
      estimatedUnitCost: '$1.50',
      plannedDate: '',
    },
  ],
  canMaintain: true,
  ...over,
});

const ALL = [
  A530,
  ...['Go', 'Save', 'Cancel', 'Details', 'Update', 'Delete', 'searchBgc'].map(
    (b) => `${A530}/${b}`,
  ),
  A531,
  ...['Save', 'Cancel', 'Update', 'Remove', 'Delete', 'Date', 'Copy'].map((b) => `${A531}/${b}`),
];

const ME: Me = {
  userId: 'IDIR\\X',
  displayName: 'X',
  identityProvider: 'IDIR',
  effectiveRole: 'RESULTS_UPDATE',
  roles: [],
  ministry: true,
  orgUnitNo: 10,
  orgLevel: 'D',
  clientNumber: '',
  clientNumbers: [],
  actions: ALL,
};

const Where = () => {
  const l = useLocation();
  return (
    <div data-testid="where">
      {l.pathname}
      {l.search}|{(l.state as { message?: string } | null)?.message ?? ''}
    </div>
  );
};

function renderAt(url: string, actions: string[] = ALL) {
  const me: MeContextShape = {
    me: { ...ME, actions },
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  render(
    <MeContext value={me}>
      <NotificationProvider>
        <MemoryRouter initialEntries={[url]}>
          <Routes>
            <Route path="/admin/treatment-regimes/*" element={<TreatmentRegimeRoutes />} />
            <Route path="*" element={<Where />} />
          </Routes>
        </MemoryRouter>
      </NotificationProvider>
    </MeContext>,
  );
}

const page = () => document.querySelector('.treatment-regimes') as HTMLElement;
const btn = (name: string) => within(page()).getByRole('button', { name });

describe('activity xref filter (silvBaseTechMethFundFilter.js)', () => {
  it('filters tech by base, method by base and tech, objectives by base', () => {
    const rows = parseTechMeth(XREF);
    expect(baseOptions(rows).map((o) => o.code)).toEqual(['PL', 'SU']);
    expect(techOptions(rows, 'PL').map((o) => o.code)).toEqual(['PL']);
    expect(methodOptions(rows, 'PL', 'PL').map((o) => o.code)).toEqual(['', 'CA']);
    expect(methodOptions(rows, 'SU', '').map((o) => o.code)).toEqual(['RESID']);
    expect(objectiveOptions(OBJ, 'SU').map((o) => o.code)).toEqual(['SI']);
  });
});

describe('RESULTS530 Treatment Regime List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    listRegimes.mockResolvedValue({
      orgUnitNo: 10,
      regimes: [regime(1), regime(2, 'Y')],
      canMaintain: true,
    });
  });

  it("lists a district user's own org unit on entry", async () => {
    renderAt('/admin/treatment-regimes');
    expect(await screen.findByText('Regime 1')).toBeInTheDocument();
    expect(listRegimes).toHaveBeenCalledWith(10);
    expect(screen.getByText('rows returned').textContent).toContain('2');
  });

  it('disables Delete for a regime with activities and without permission', async () => {
    renderAt('/admin/treatment-regimes');
    const rows = await screen.findAllByRole('row');
    expect(within(rows[1]).getByRole('button', { name: 'Delete' })).toBeEnabled();
    expect(within(rows[2]).getByRole('button', { name: 'Delete' })).toBeDisabled();
  });

  it('disables Save, Update and Delete without district jurisdiction', async () => {
    listRegimes.mockResolvedValue({ orgUnitNo: 11, regimes: [regime(1)], canMaintain: false });
    renderAt('/admin/treatment-regimes');
    await screen.findByText('Regime 1');
    expect(btn('Save')).toBeDisabled();
    expect(btn('Update')).toBeDisabled();
    expect(btn('Delete')).toBeDisabled();
    expect(btn('Details')).toBeEnabled();
  });

  it('Update loads the row; Save sends it and shows the legacy message', async () => {
    saveRegime.mockResolvedValue({ orgUnitNo: 10, regimes: [regime(1)], canMaintain: true });
    renderAt('/admin/treatment-regimes');
    await screen.findByText('Regime 1');
    await userEvent.click(
      within((await screen.findAllByRole('row'))[1]).getByRole('button', { name: 'Update' }),
    );
    expect(screen.getByLabelText('Name')).toHaveValue('Regime 1');
    await userEvent.click(btn('Save'));
    await waitFor(() => expect(saveRegime).toHaveBeenCalled());
    expect(saveRegime.mock.calls[0][0]).toMatchObject({
      treatmentRegimeId: 1,
      revisionCount: 3,
      orgUnitNo: 10,
      treatmentRegimeName: 'Regime 1',
    });
    expect(await screen.findByText(List.SAVE_SUCCESS)).toBeInTheDocument();
  });

  it('shows the legacy rule messages', async () => {
    saveRegime.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'k',
            severity: 'ERROR',
            field: 'treatmentRegimeName',
            message: 'Name is mandatory.',
          },
        ],
        422,
      ),
    );
    renderAt('/admin/treatment-regimes');
    await screen.findByText('Regime 1');
    await userEvent.click(btn('Save'));
    expect((await screen.findAllByText('Name is mandatory.')).length).toBeGreaterThan(0);
  });

  it('copy mode: the opening org unit, read-only, Details carries the opening', async () => {
    getTombstone.mockResolvedValue({ keys: { orgUnitNo: '10' } });
    renderAt('/admin/treatment-regimes?copyToOpening=42');
    await screen.findByText('Regime 1');
    expect(getTombstone).toHaveBeenCalledWith('42');
    expect(btn('Save')).toBeDisabled();
    expect(btn('Cancel')).toBeDisabled();
    expect(screen.getByLabelText('Name')).toBeDisabled();
    getRegimeDetails.mockResolvedValue(details({ openingId: 42 }));
    await userEvent.click(
      within((await screen.findAllByRole('row'))[1]).getByRole('button', { name: 'Details' }),
    );
    await waitFor(() => expect(getRegimeDetails).toHaveBeenCalledWith(1, 42));
  });

  it('refuses entry without the screen action', () => {
    renderAt('/admin/treatment-regimes', [A531]);
    // In the error snackbar and in the page placeholder.
    expect(screen.getAllByText('Not authorized').length).toBeGreaterThan(0);
  });
});

describe('RESULTS531 Treatment Regime Details', () => {
  beforeEach(() => vi.clearAllMocks());

  it('maintenance mode lists the activities with the joined objectives and the edit row', async () => {
    getRegimeDetails.mockResolvedValue(details());
    renderAt('/admin/treatment-regimes/5');
    expect(await screen.findByText('$1.50')).toBeInTheDocument();
    expect(getRegimeDetails).toHaveBeenCalledWith(5, null);
    expect(screen.getByText('FG', { exact: false })).toBeInTheDocument();
    expect(screen.getByLabelText('Offset')).toBeInTheDocument();
    // The regime has activities: its Delete is off.
    expect(within(page()).getAllByRole('button', { name: 'Delete' })[0]).toBeDisabled();
    expect(
      screen.queryByRole('button', { name: 'Copy Regime Activities' }),
    ).not.toBeInTheDocument();
  });

  it('Update loads the activity into the filtered dropdowns and Save sends it', async () => {
    getRegimeDetails.mockResolvedValue(details());
    saveRegimeActivity.mockResolvedValue(details());
    renderAt('/admin/treatment-regimes/5');
    await screen.findByText('$1.50');
    await userEvent.click(btn('Update'));
    expect(screen.getByLabelText('Base')).toHaveValue('PL');
    expect(screen.getByLabelText('Method')).toHaveValue('CA');
    await userEvent.click(btn('Save'));
    await waitFor(() => expect(saveRegimeActivity).toHaveBeenCalled());
    expect(saveRegimeActivity.mock.calls[0]).toEqual([
      5,
      expect.objectContaining({
        treatmentRegimeActivityId: 7,
        activityStartOffsetYears: '2',
        silvBaseCode: 'PL',
      }),
    ]);
    expect(await screen.findByText(Details.SAVE_SUCCESS)).toBeInTheDocument();
  });

  it('copy mode: Copy needs a planned date; Recalculate sends the last date used', async () => {
    getRegimeDetails.mockResolvedValue(details({ openingId: 42 }));
    recalculatePlanDates.mockResolvedValue(
      details({
        openingId: 42,
        overrideActivationDate: '2020-01-01',
        activities: details().activities.map((a) => ({ ...a, plannedDate: '2022-01-01' })),
      }),
    );
    copyRegime.mockResolvedValue({ openingId: 42, activityTreatmentUnitIds: [1] });
    renderAt('/admin/treatment-regimes/5?copyToOpening=42');
    await screen.findByText('$1.50');
    expect(getRegimeDetails).toHaveBeenCalledWith(5, 42);
    expect(btn('Copy Regime Activities')).toBeDisabled();
    expect(screen.queryByLabelText('Offset')).not.toBeInTheDocument();
    await userEvent.type(
      screen.getByLabelText('Over-ride Activation Date (YYYY-MM-DD)'),
      '2020-01-01',
    );
    await userEvent.click(btn('Recalculate Plan. Date'));
    await waitFor(() => expect(recalculatePlanDates).toHaveBeenCalledWith(5, 42, '2020-01-01', ''));
    expect(await screen.findByText(Details.RECALCULATED)).toBeInTheDocument();
    await userEvent.click(btn('Copy Regime Activities'));
    await waitFor(() => expect(copyRegime).toHaveBeenCalledWith(42, 5, '2020-01-01', '2020-01-01'));
    expect((await screen.findByTestId('where')).textContent).toBe(
      `/openings/42/activities|${Details.COPY_SUCCESS}`,
    );
  });

  it('a failed copy stays on the screen with the legacy message', async () => {
    getRegimeDetails.mockResolvedValue(
      details({
        openingId: 42,
        activities: details().activities.map((a) => ({ ...a, plannedDate: '2022-01-01' })),
      }),
    );
    copyRegime.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'k',
            severity: 'ERROR',
            message: 'The Objective specified is not valid for the Base.',
          },
        ],
        422,
      ),
    );
    renderAt('/admin/treatment-regimes/5?copyToOpening=42');
    await screen.findByText('$1.50');
    await userEvent.click(btn('Copy Regime Activities'));
    expect(
      await screen.findByText('The Objective specified is not valid for the Base.'),
    ).toBeInTheDocument();
  });
});
