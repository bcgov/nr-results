import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type * as ActivitySearchModule from '@/services/activitySearch';
import type { ActivitySearchRow } from '@/services/activitySearch';

import ActivitySearchPanel, {
  NONE_SELECTED,
  REASSIGN_CONFIRM,
  type ActivitySelectProject,
} from './ActivitySearchPanel';

const searchActivities = vi.fn();

vi.mock('@/services/activitySearch', async (orig) => ({
  ...(await orig<typeof ActivitySearchModule>()),
  getActivitySearchDefaults: vi.fn(async () => ({
    orgUnit: '1817',
    clientNumber: '00012345',
    clientName: 'ACME FOREST',
    activityStatusInd: 'B',
    resultsInd: 'R',
    sort: 'O',
    clientLocked: true,
  })),
  searchActivities: (...args: unknown[]) => searchActivities(...args),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const row = (id: number, project: number | null): ActivitySearchRow => ({
  openingDisp: ' 82A 007 0.0   12',
  forestFileId: 'A12345',
  cuttingPermitId: null,
  timberMark: 'TM1',
  cutBlockId: '1',
  activityTreatmentUnitId: id,
  silvBaseCode: 'PL',
  silvTechniqueCode: 'CA',
  silvMethodCode: 'HAND',
  fiaProjectId: null,
  openCategoryCode: 'FTML',
  openingId: 42,
  silvicultureProjectId: project,
  revisionCount: null,
  projectId: project ? 'PL2006DAB0004' : null,
  silvProjectStatusCode: project ? 'PLN' : null,
  completionDate: '2024-05-01',
  resultsInd: 'N',
  distAdminZone: null,
  silvFundSrceCode: 'BCT',
});

const page = (rows: ActivitySearchRow[]) => ({
  content: rows,
  page: 0,
  size: 50,
  totalElements: rows.length,
  clientName: 'ACME FOREST',
  messages: [],
});

function renderPanel(
  actions: string[],
  props: { project?: ActivitySelectProject; onSelect?: (r: ActivitySearchRow[]) => void } = {},
) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MemoryRouter>
      <MeContext value={me}>
        <ActivitySearchPanel
          {...props}
          persistKey={props.project ? undefined : 'results:activitySearch'}
        />
      </MeContext>
    </MemoryRouter>,
  );
}

const PROJECT: ActivitySelectProject = {
  silvicultureProjectId: '77',
  orgUnit: '1999',
  silvBaseCode: 'PL',
};

describe('RESULTS105 Activity Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchActivities.mockReset();
  });

  it('applies the normal-mode defaults and locks a licensee to their client', async () => {
    renderPanel([]);
    const client = await screen.findByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client).toHaveValue('00012345 — ACME FOREST'));
    expect(screen.getByLabelText('Both', { selector: '#as-status-b' })).toBeChecked();
    expect(screen.getByLabelText('Results')).toBeChecked();
  });

  it('shows the legacy rule messages the API returns', async () => {
    searchActivities.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.error.user.searchCriteriaRequired',
            severity: 'ERROR',
            message:
              'If one of Opening, Licence No, Timber Mark, Opening Id or Project ID is not included, then a minimum of two criteria must be entered.',
          },
        ],
        422,
      ),
    );
    renderPanel([]);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    expect(
      await screen.findByText(/a minimum of two criteria must be entered/),
    ).toBeInTheDocument();
  });

  it('offers Details with the grant and no checkboxes in normal mode', async () => {
    searchActivities.mockResolvedValue(page([row(5, null)]));
    renderPanel(['RESULTS105ACTIVITYSEARCHACTION/Details']);
    await userEvent.type(await screen.findByLabelText('Licence No'), 'A1');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('1 rows returned')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Details' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Select activity 5')).not.toBeInTheDocument();
  });

  it('select mode: fixed org unit, Unassigned / Planned defaults, project sent', async () => {
    searchActivities.mockResolvedValue(page([row(5, null)]));
    renderPanel(['RESULTS105ACTIVITYSEARCHACTION/Select'], { project: PROJECT, onSelect: vi.fn() });
    await waitFor(() => expect(screen.getByLabelText('Unassigned')).toBeChecked());
    expect(screen.getByLabelText('Planned')).toBeChecked();
    expect(screen.getByLabelText('Org Unit')).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await screen.findByText('1 rows returned');
    expect(searchActivities).toHaveBeenCalledWith(
      expect.objectContaining({
        silvicultureProjectId: '77',
        orgUnit: '1999',
        silvBaseCode: 'PL',
        activityStatusInd: 'U',
        resultsInd: 'P',
      }),
      0,
    );
  });

  it('select mode: Select with nothing checked shows the legacy alert', async () => {
    const onSelect = vi.fn();
    searchActivities.mockResolvedValue(page([row(5, null)]));
    renderPanel(['RESULTS105ACTIVITYSEARCHACTION/Select'], { project: PROJECT, onSelect });
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await screen.findByText('1 rows returned');
    await userEvent.click(screen.getByRole('button', { name: 'Select' }));
    expect(screen.getByText(NONE_SELECTED)).toBeInTheDocument();
    expect(onSelect).not.toHaveBeenCalled();
  });

  it('select mode: returns unassigned rows directly and confirms re-assigning others', async () => {
    const onSelect = vi.fn();
    searchActivities.mockResolvedValue(page([row(5, null), row(6, 12)]));
    renderPanel(['RESULTS105ACTIVITYSEARCHACTION/Select'], { project: PROJECT, onSelect });
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await screen.findByText('2 rows returned');

    await userEvent.click(screen.getByLabelText('Select activity 5'));
    await userEvent.click(screen.getByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenLastCalledWith([
      expect.objectContaining({ activityTreatmentUnitId: 5 }),
    ]);

    await userEvent.click(screen.getByLabelText('Select activity 6'));
    await userEvent.click(screen.getByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledTimes(1);
    expect(screen.getByText(REASSIGN_CONFIRM)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'OK' }));
    expect(onSelect).toHaveBeenLastCalledWith([
      expect.objectContaining({ activityTreatmentUnitId: 5 }),
      expect.objectContaining({ activityTreatmentUnitId: 6 }),
    ]);
  });
});
