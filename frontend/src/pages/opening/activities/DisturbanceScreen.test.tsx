import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS } from '@/services/openingTombstone';

import type { Disturbance } from './disturbanceApi';
import DisturbanceScreen from './DisturbanceScreen';

const newDisturbance = vi.fn();
const getDisturbance = vi.fn();
const saveDisturbance = vi.fn();
const deleteDisturbance = vi.fn();
vi.mock('./disturbanceApi', () => ({
  newDisturbance: (...a: unknown[]) => newDisturbance(...a),
  getDisturbance: (...a: unknown[]) => getDisturbance(...a),
  saveDisturbance: (...a: unknown[]) => saveDisturbance(...a),
  deleteDisturbance: (...a: unknown[]) => deleteDisturbance(...a),
}));
vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => ({
    entries:
      code === 'results.lookup.disturbanceCodes'
        ? [
            { code: 'B', description: 'Burn', effectiveDate: null, expiryDate: null },
            { code: 'L', description: 'Logged', effectiveDate: null, expiryDate: null },
          ]
        : code === 'results.lookup.silvSystemCodes'
          ? [{ code: 'CC', description: 'Clearcut', effectiveDate: null, expiryDate: null }]
          : [{ code: 'CC;R;F', description: 'CC;R;F', effectiveDate: null, expiryDate: null }],
    loading: false,
    error: null,
  }),
}));
vi.mock('@/components/search/SilvSystemLookup', () => ({ default: () => null }));

const D: Disturbance = {
  activityTreatmentUnitId: 9,
  activityLicenseeId: '',
  silvBaseCode: 'DN',
  silvBaseCodeDesc: 'DN - Denudation',
  silvTechniqueCode: '',
  silvSystemCode: '',
  silvSystemVariantCode: '',
  silvCutPhaseCode: '',
  drForestFileId: 'A1',
  drCuttingPermitId: '',
  drCutBlockId: 'B1',
  disturbanceStartDate: '2020-01-01',
  atuCompletionDate: '',
  treatmentAmount: '12.5',
  resultsInd: 'Y',
  disturbanceCode: 'B',
  disturbanceCompletedInd: 'N',
  commentsInd: 'Y',
  mapImageInd: 'N',
  revisionCount: 5,
  openingRevisionCount: 3,
  disturbanceRecordCount: 1,
  forestCoverExistsInd: 'N',
  notFoundWarning: false,
};

const Where: FC = () => {
  const l = useLocation();
  return <div data-testid="where">{l.pathname}</div>;
};
const where = () => screen.getByTestId('where').textContent;
const reload = vi.fn(() => Promise.resolve());

function renderAt(path: string, actions: string[] = ['*']) {
  const can = (a: string) => actions.includes('*') || actions.includes(a);
  const me = {
    me: null,
    isLoading: false,
    error: null,
    can,
    reload: () => undefined,
  } as MeContextShape;
  const opening = {
    openingId: 42,
    tombstone: null,
    saveEnabled: can,
    keyCheck: () => ({ openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS }),
    reload,
  } as unknown as OpeningContextShape;
  return render(
    <MeContext value={me}>
      <OpeningContext value={opening}>
        <NotificationProvider>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route
                path="/openings/42/activities/disturbance/new"
                element={<DisturbanceScreen />}
              />
              <Route
                path="/openings/42/activities/disturbance/:atuId"
                element={<DisturbanceScreen />}
              />
              <Route path="*" element={<div>list</div>} />
            </Routes>
            <Where />
          </MemoryRouter>
        </NotificationProvider>
      </OpeningContext>
    </MeContext>,
  );
}

describe('RESULTS316 Disturbance Results', () => {
  beforeEach(() => {
    [newDisturbance, getDisturbance, saveDisturbance, deleteDisturbance, reload].forEach((m) =>
      m.mockReset(),
    );
    reload.mockResolvedValue(undefined);
    getDisturbance.mockResolvedValue(D);
    newDisturbance.mockResolvedValue({ ...D, activityTreatmentUnitId: null, revisionCount: null });
  });

  it('loads an existing disturbance', async () => {
    renderAt('/openings/42/activities/disturbance/9');
    expect(await screen.findByDisplayValue('2020-01-01')).toBeInTheDocument();
    expect(getDisturbance).toHaveBeenCalledWith(42, 9);
    expect(screen.getByText('DN - Denudation')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Yes' })).toBeInTheDocument();
  });

  it('a new disturbance has Delete disabled and no comments link', async () => {
    renderAt('/openings/42/activities/disturbance/new');
    await screen.findByDisplayValue('2020-01-01');
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
    expect(screen.queryByRole('link', { name: 'Yes' })).not.toBeInTheDocument();
  });

  it('Save adds and moves to the new disturbance', async () => {
    saveDisturbance.mockResolvedValue({ ...D, activityTreatmentUnitId: 77 });
    renderAt('/openings/42/activities/disturbance/new');
    await screen.findByDisplayValue('2020-01-01');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(where()).toBe('/openings/42/activities/disturbance/77'));
    expect(saveDisturbance).toHaveBeenCalledWith(
      42,
      null,
      expect.objectContaining({
        revisionCount: null,
        openingRevisionCount: 3,
        disturbanceCode: 'B',
      }),
    );
    expect(reload).toHaveBeenCalled();
  });

  it('Save changes and shows the legacy message', async () => {
    saveDisturbance.mockResolvedValue(D);
    renderAt('/openings/42/activities/disturbance/9');
    await screen.findByDisplayValue('2020-01-01');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(saveDisturbance).toHaveBeenCalledWith(
      42,
      9,
      expect.objectContaining({ revisionCount: 5 }),
    );
  });

  it('shows rule failures', async () => {
    saveDisturbance.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'k',
            severity: 'ERROR',
            field: 'treatmentAmount',
            message: 'Disturbance Area is mandatory.',
          },
        ],
        422,
      ),
    );
    renderAt('/openings/42/activities/disturbance/9');
    await screen.findByDisplayValue('2020-01-01');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect((await screen.findAllByText('Disturbance Area is mandatory.')).length).toBeGreaterThan(
      0,
    );
  });

  it('view-only cannot save or delete', async () => {
    renderAt('/openings/42/activities/disturbance/9', ['RESULTS316DISTURBRSLTSACTION']);
    await screen.findByDisplayValue('2020-01-01');
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
  });

  it('the complete checkbox needs an end date unless already complete', async () => {
    renderAt('/openings/42/activities/disturbance/9');
    await screen.findByDisplayValue('2020-01-01');
    expect(screen.getByLabelText('Disturbance Complete')).toBeDisabled();
    await userEvent.type(screen.getByLabelText('Disturbance End Date (YYYY-MM-DD)'), '2020-02-01');
    expect(screen.getByLabelText('Disturbance Complete')).toBeEnabled();
  });

  it('changing the system clears variant and phase; variants follow the xref', async () => {
    getDisturbance.mockResolvedValue({
      ...D,
      disturbanceCode: 'L',
      silvSystemCode: 'CC',
      silvSystemVariantCode: 'R',
      silvCutPhaseCode: 'F',
    });
    renderAt('/openings/42/activities/disturbance/9');
    await screen.findByDisplayValue('2020-01-01');
    expect(screen.getByLabelText('Variant')).toHaveValue('R');
    await userEvent.selectOptions(screen.getByLabelText('Silviculture Systems - System'), '');
    expect(screen.getByLabelText('Variant')).toHaveValue('');
    expect(screen.getByLabelText('Cut Phase')).toHaveValue('');
  });

  it('Delete confirms and returns to the list', async () => {
    deleteDisturbance.mockResolvedValue(undefined);
    renderAt('/openings/42/activities/disturbance/9');
    await screen.findByDisplayValue('2020-01-01');
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(screen.getByText('Are you sure you want to delete?')).toBeInTheDocument();
    await userEvent.click(screen.getAllByRole('button', { name: 'Delete' }).at(-1)!);
    await waitFor(() => expect(where()).toBe('/openings/42/activities'));
    expect(deleteDisturbance).toHaveBeenCalledWith(
      42,
      9,
      expect.objectContaining({ revisionCount: 5, openingRevisionCount: 3 }),
    );
  });

  it('shows the legacy not-found warning', async () => {
    getDisturbance.mockResolvedValue({ ...D, notFoundWarning: true });
    renderAt('/openings/42/activities/disturbance/9');
    expect(await screen.findByText('No disturbance results found')).toBeInTheDocument();
  });
});
