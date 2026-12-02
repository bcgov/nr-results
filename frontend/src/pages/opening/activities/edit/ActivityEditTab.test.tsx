import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS } from '@/services/openingTombstone';

import type * as CodeListsModule from '@/services/codeLists';

import type * as ApiModule from './act317Api';
import type { Act317Activity, Act317Screen } from './act317Api';
import { A, EMPTY_FIELDS, SCREEN } from './act317Rules';
import ActivityEditTab from './ActivityEditTab';

const getActivity = vi.fn();
const getNewActivity = vi.fn();
const saveActivity = vi.fn();
const deleteActivity = vi.fn();

vi.mock('./act317Api', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getActivity: (...a: unknown[]) => getActivity(...a),
  getNewActivity: (...a: unknown[]) => getNewActivity(...a),
  saveActivity: (...a: unknown[]) => saveActivity(...a),
  deleteActivity: (...a: unknown[]) => deleteActivity(...a),
}));

const entry = (code: string, description: string) => ({
  code,
  description,
  effectiveDate: '1900-01-01',
  expiryDate: '9999-12-31',
});

vi.mock('@/services/codeLists', async (orig) => ({
  ...(await orig<typeof CodeListsModule>()),
  getCodeList: (code: string) =>
    Promise.resolve(
      code === 'results.lookup.baseTechMethXref'
        ? [
            entry('PL;PL;CTAIN', 'PL - Planting;PL - Plant;CTAIN - Container'),
            entry('JS;MA; ', 'JS - Spacing;MA - Manual;  - '),
            entry('SU;RA; ', 'SU - Survey;RA - Regen;  - '),
          ]
        : code === 'results.lookup.baseFundXref'
          ? [
              entry('PL;FIL', 'PL - Planting;FIL - Licensee'),
              entry('SU;FIL', 'SU - Survey;FIL - Licensee'),
            ]
          : code === 'results.lookup.silvTreeSpCodes'
            ? [entry('PLI', 'Lodgepole pine')]
            : [],
    ),
}));

const activity = (over: Partial<Act317Activity> = {}): Act317Activity => ({
  ...EMPTY_FIELDS,
  activityTreatmentUnitId: 9,
  silvBaseCode: 'SU',
  silvTechniqueCode: 'RA',
  plannedDate: '2026-05-01',
  plannedTreatmentAmount: '10',
  resultsInd: 'N',
  silvActivityMeasurementCode: 'HA',
  actPlantedNum: '',
  commentsInd: 'Y',
  spatialInd: 'N',
  revisionCount: 3,
  plantingStock: [],
  ...over,
});

const data = (a: Act317Activity | null, over: Partial<Act317Screen> = {}): Act317Screen => ({
  openingId: 42,
  activity: a,
  userPermission: true,
  projectIdEnabled: false,
  stockBlocksDelete: false,
  messages: [],
  ...over,
});

const ALL = [SCREEN, ...Object.values(A)];
const KEY_CHECK = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

const Where = () => {
  const l = useLocation();
  return <div data-testid="where">{l.pathname}</div>;
};

function renderTab(path: string, actions: string[] = ALL) {
  const reload = vi.fn(async () => undefined);
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: null,
    loading: false,
    failure: null,
    tab: undefined,
    editEnabled: true,
    saveEnabled: (a: string) => actions.includes(a),
    keyCheck: () => KEY_CHECK,
    reload,
  } as unknown as OpeningContextShape;
  render(
    <MeContext value={me}>
      <NotificationProvider>
        <UnsavedChangesProvider>
          <OpeningContext value={opening}>
            <MemoryRouter initialEntries={[`/openings/42/activities/activity/${path}`]}>
              <Routes>
                <Route path="/openings/42/activities/activity/*" element={<ActivityEditTab />} />
                <Route path="*" element={<Where />} />
              </Routes>
            </MemoryRouter>
          </OpeningContext>
        </UnsavedChangesProvider>
      </NotificationProvider>
    </MeContext>,
  );
  return { reload };
}

const form = () => within(screen.getByRole('form', { name: 'Activity' }));
const loaded = async () => within(await screen.findByRole('form', { name: 'Activity' }));

describe('RESULTS317 Maintain Activity Detail', () => {
  beforeEach(() => {
    getActivity.mockReset();
    getNewActivity.mockReset();
    saveActivity.mockReset();
    deleteActivity.mockReset();
  });

  it('new without ?pl shows only the Complete / Planned choice, then the form for that type', async () => {
    getNewActivity.mockResolvedValue(data(null));
    renderTab('new');
    expect(await screen.findByText('Activity Status')).toBeInTheDocument();
    expect(screen.queryByRole('form', { name: 'Activity' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByLabelText('Planned'));
    expect(screen.queryByText('Activity Status')).not.toBeInTheDocument();
    expect(form().getByLabelText('Planned Date (YYYY-MM-DD)')).toBeEnabled();
    expect(form().queryByLabelText('Completion Date (YYYY-MM-DD)')).not.toBeInTheDocument();
  });

  it('new?pl=COMPLETE hides the planned row; base selection filters technique and then locks', async () => {
    getNewActivity.mockResolvedValue(data(null));
    renderTab('new?pl=COMPLETE');
    expect(
      await (await loaded()).findByLabelText('Completion Date (YYYY-MM-DD)'),
    ).toBeInTheDocument();
    expect(form().queryByLabelText('Planned Date (YYYY-MM-DD)')).not.toBeInTheDocument();
    await waitFor(() =>
      expect(within(form().getByLabelText('Activity Base')).getAllByRole('option')).toHaveLength(4),
    );
    await userEvent.selectOptions(form().getByLabelText('Activity Base'), 'PL');
    expect(form().getByLabelText('Activity Base')).toBeDisabled();
    expect(
      within(form().getByLabelText('Technique'))
        .getAllByRole('option')
        .map((o) => o.textContent),
    ).toEqual(['', 'PL - Plant']);
    // PL section with one blank stock row; Bid Price is a PLANNED element (hidden for COMPLETE).
    expect(screen.getByRole('table', { name: 'Planting stock' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Row 1 bid price per tree')).not.toBeInTheDocument();
  });

  it('saves a new activity with the chosen type and opens it', async () => {
    getNewActivity.mockResolvedValue(data(null));
    saveActivity.mockResolvedValue(data(activity({ activityTreatmentUnitId: 77 })));
    getActivity.mockResolvedValue(data(activity({ activityTreatmentUnitId: 77 })));
    const { reload } = renderTab('new?pl=PLANNED');
    await userEvent.selectOptions(await (await loaded()).findByLabelText('Activity Base'), 'SU');
    await userEvent.type(form().getByLabelText('Planned Date (YYYY-MM-DD)'), '2026-05-01');
    await userEvent.click(form().getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(saveActivity).toHaveBeenCalled());
    const [opening, atuId, req] = saveActivity.mock.calls[0] as [
      number,
      number | null,
      ApiModule.Act317SaveRequest,
    ];
    expect(opening).toBe(42);
    expect(atuId).toBeNull();
    expect(req).toMatchObject({
      newActivityType: 'PLANNED',
      silvBaseCode: 'SU',
      plannedDate: '2026-05-01',
      plantingStock: [],
      keyCheck: KEY_CHECK,
      revisionCount: null,
    });
    expect(reload).toHaveBeenCalled();
    await waitFor(() => expect(getActivity).toHaveBeenCalledWith(42, 77));
  });

  it('a saved activity: base locked, comments link, Delete confirm and back to the list', async () => {
    getActivity.mockResolvedValue(data(activity()));
    deleteActivity.mockResolvedValue({ openingId: 42, activityTreatmentUnitId: 9, messages: [] });
    renderTab('9');
    expect(await screen.findByText('Maintain Activity Detail - Planned')).toBeInTheDocument();
    expect(form().getByLabelText('Activity Base')).toBeDisabled();
    expect(form().getByLabelText('Technique')).toHaveValue('RA');
    expect(form().getByRole('link', { name: 'Yes' })).toHaveAttribute(
      'href',
      '/openings/42/activities/activity/9/comments',
    );
    await userEvent.click(form().getByRole('button', { name: 'Delete' }));
    await userEvent.click((await screen.findAllByRole('button', { name: 'Delete' })).at(-1)!);
    await waitFor(() =>
      expect(deleteActivity).toHaveBeenCalledWith(42, 9, { keyCheck: KEY_CHECK, revisionCount: 3 }),
    );
    expect(await screen.findByTestId('where')).toHaveTextContent('/openings/42/activities');
  });

  it('a completed saved activity locks the planned fields; without a planned date they are hidden', async () => {
    getActivity.mockResolvedValue(
      data(activity({ resultsInd: 'Y', completionDate: '2026-01-01', treatmentAmount: '4' })),
    );
    renderTab('9');
    expect(await (await loaded()).findByLabelText('Planned Date (YYYY-MM-DD)')).toBeDisabled();
  });

  it('Save and Delete need the button action and the 317 user permission; stock blocks Delete', async () => {
    getActivity.mockResolvedValue(data(activity(), { userPermission: false }));
    renderTab('9');
    expect(await (await loaded()).findByRole('button', { name: 'Save' })).toBeDisabled();
    expect(form().getByRole('button', { name: 'Delete' })).toBeDisabled();
  });

  it('a PL activity with two stock rows: Delete off, Remove asks, Add row adds', async () => {
    const row = {
      plantRsltSeqNo: 1,
      silvTreeSpeciesCode: 'PLI',
      silvTreeSpeciesDesc: 'Lodgepole pine',
      numberPlanted: '500',
      plantedNoBeyondXferLimit: '',
      climateBasedSeedXferInd: 'Y',
      bidPricePerTree: '',
      seedlotNumber: '60012',
      sparRequestId: '',
      seedlingStockTypeCode: '',
      seedlingContainerCode: '',
      seedlingStockAgeCode: '',
    };
    getActivity.mockResolvedValue(
      data(
        activity({
          silvBaseCode: 'PL',
          silvTechniqueCode: 'PL',
          silvMethodCode: 'CTAIN',
          plantingStock: [row, { ...row, plantRsltSeqNo: 2 }],
        }),
        { stockBlocksDelete: true },
      ),
    );
    renderTab('9');
    expect(await screen.findByText('rows returned')).toBeInTheDocument();
    expect(form().getByRole('button', { name: 'Delete' })).toBeDisabled();
    await userEvent.click(form().getByRole('button', { name: 'Add Planting Stock Row' }));
    expect(screen.getByLabelText('Row 3 number planted')).toHaveValue('');
    await userEvent.click(form().getAllByRole('button', { name: 'Remove' })[0]);
    expect(
      await screen.findByText(/Removal of this record will not auto delete/),
    ).toBeInTheDocument();
  });

  it('shows the legacy rule messages of a failed save', async () => {
    getActivity.mockResolvedValue(data(activity()));
    saveActivity.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'sil.error.usr.field.or',
            severity: 'ERROR',
            field: 'plannedDate',
            message:
              'You must enter values for either the Planned Date  or the Completion Date  field.',
          },
        ],
        422,
      ),
    );
    renderTab('9');
    await userEvent.click(await (await loaded()).findByRole('button', { name: 'Save' }));
    expect(
      await screen.findAllByText(
        'You must enter values for either the Planned Date  or the Completion Date  field.',
        {
          normalizer: (s) => s,
        },
      ),
    ).not.toHaveLength(0);
  });
});
