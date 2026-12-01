import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import ActivitiesTab from './ActivitiesTab';
import type { ActivityList, ActivityRow } from './activitiesApi';

const getActivities = vi.fn();
const getActivitySummary = vi.fn();
const deleteActivity = vi.fn();

vi.mock('./activitiesApi', () => ({
  getActivities: (...a: unknown[]) => getActivities(...a),
  getActivitySummary: (...a: unknown[]) => getActivitySummary(...a),
  deleteActivity: (...a: unknown[]) => deleteActivity(...a),
}));
vi.mock('./DisturbanceScreen', () => ({ default: () => <div>316 screen</div> }));
vi.mock('./edit/ActivityEditTab', () => ({ default: () => <div>317 screen</div> }));
vi.mock('@/pages/opening/comments/CommentRoutes', () => ({
  CommentRoutes: ({
    owner,
    exitTo,
  }: {
    owner: { source: string; activityTreatmentUnitId?: number };
    exitTo: string;
  }) => (
    <div>
      comments {owner.source} {owner.activityTreatmentUnitId ?? ''} back to {exitTo}
    </div>
  ),
}));

const row = (over: Partial<ActivityRow>): ActivityRow => ({
  resultsInd: 'Y',
  activityTreatmentUnitId: 1,
  silvBaseCode: 'PL',
  silvTechniqueCode: 'PL',
  silvMethodCode: 'CTAIN',
  silvObjective: '',
  atuStartDate: '',
  completionDate: '2020-01-01',
  plannedDate: '',
  treatmentAmount: '12.5',
  silvFundSrceCode: 'IA',
  projectId: '',
  cmt: 'N',
  map: 'N',
  revisionCount: 3,
  ...over,
});

const LIST: ActivityList = {
  openingId: 42,
  sortOrder: 'COMPLETION_DATE',
  trialComment: 'No',
  maxDisturbanceStartDate: '',
  maxDisturbanceEndDate: '',
  disturbanceRecordCount: 1,
  forestCoverExistsInd: 'N',
  rows: [
    row({ activityTreatmentUnitId: 9, silvBaseCode: 'DN', silvTechniqueCode: 'L' }),
    row({ activityTreatmentUnitId: 10, resultsInd: 'N', silvBaseCode: 'SU', cmt: 'Y' }),
  ],
};

const Where: FC = () => {
  const l = useLocation();
  return <div data-testid="where">{l.pathname + l.search}</div>;
};

function renderTab(
  path: string | { pathname: string; state: unknown },
  actions: string[] = ['*'],
  status = 'APP',
) {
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
    tombstone: {
      keys: { ...EMPTY_KEYS, openingId: '42' },
      openingStatusCode: status,
    } as unknown as Tombstone,
    loading: false,
    failure: null,
    saveEnabled: can,
    keyCheck: () => ({ openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS }),
    reload: () => Promise.resolve(),
  } as unknown as OpeningContextShape;
  return render(
    <MeContext value={me}>
      <OpeningContext value={opening}>
        <NotificationProvider>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route path="/openings/42/activities/*" element={<ActivitiesTab />} />
              <Route path="*" element={<div>elsewhere</div>} />
            </Routes>
            <Where />
          </MemoryRouter>
        </NotificationProvider>
      </OpeningContext>
    </MeContext>,
  );
}

const where = () => screen.getByTestId('where').textContent;

describe('Activities tab routing', () => {
  beforeEach(() => {
    [getActivities, getActivitySummary, deleteActivity].forEach((m) => m.mockReset());
    getActivities.mockResolvedValue(LIST);
  });

  it('resolves a DN activity id to the disturbance screen', async () => {
    getActivitySummary.mockResolvedValue({
      activityTreatmentUnitId: 9,
      openingId: 42,
      silvBaseCode: 'DN',
      resultsInd: 'Y',
    });
    renderTab('/openings/42/activities/9');
    await waitFor(() => expect(where()).toBe('/openings/42/activities/disturbance/9'));
    expect(screen.getByText('316 screen')).toBeInTheDocument();
    expect(getActivitySummary).toHaveBeenCalledWith(42, 9);
  });

  it('resolves any other base to the 317 screen', async () => {
    getActivitySummary.mockResolvedValue({
      activityTreatmentUnitId: 10,
      openingId: 42,
      silvBaseCode: 'PL',
      resultsInd: 'N',
    });
    renderTab('/openings/42/activities/10');
    await waitFor(() => expect(where()).toBe('/openings/42/activities/activity/10'));
    expect(screen.getByText('317 screen')).toBeInTheDocument();
  });

  it('shows the failure of an unknown activity', async () => {
    getActivitySummary.mockRejectedValue(new ApiRuleFailure('Not found', [], 404));
    renderTab('/openings/42/activities/77');
    expect(await screen.findByText('Not found')).toBeInTheDocument();
  });

  it('mounts 316 new, 317 and the comment routes', async () => {
    renderTab('/openings/42/activities/disturbance/new');
    expect(screen.getByText('316 screen')).toBeInTheDocument();
  });

  it('gates 316 by its entry action', () => {
    renderTab('/openings/42/activities/disturbance/new', ['RESULTS315ACTIVITIESACTION']);
    // In the error snackbar and in the page placeholder.
    expect(screen.getAllByText('Not authorized').length).toBeGreaterThan(0);
  });

  it('routes activity comments back to the list and 316 comments back to 316', () => {
    renderTab('/openings/42/activities/comments/10/list');
    expect(
      screen.getByText(/comments RSLT 10 back to \/openings\/42\/activities$/),
    ).toBeInTheDocument();
  });

  it('routes 316 comments back to the disturbance', () => {
    renderTab('/openings/42/activities/disturbance/9/comments');
    expect(
      screen.getByText(/comments RSLT 9 back to \/openings\/42\/activities\/disturbance\/9/),
    ).toBeInTheDocument();
  });

  it('routes trial comments as opening comments', () => {
    renderTab('/openings/42/activities/comments/trial/list?type=SXTRIAL');
    expect(
      screen.getByText(/comments OPEN\s+back to \/openings\/42\/activities/),
    ).toBeInTheDocument();
  });
});

describe('RESULTS315 list', () => {
  beforeEach(() => {
    [getActivities, getActivitySummary, deleteActivity].forEach((m) => m.mockReset());
    getActivities.mockResolvedValue(LIST);
  });

  it('lists the rows and re-reads with the disturbance sort', async () => {
    renderTab('/openings/42/activities');
    expect(await screen.findByText('2')).toBeInTheDocument();
    expect(getActivities).toHaveBeenCalledWith(42, 'COMPLETION_DATE');
    getActivities.mockResolvedValue({ ...LIST, sortOrder: 'DISTURBANCE_DATE' });
    await userEvent.selectOptions(screen.getByLabelText('Sort Order'), 'DISTURBANCE_DATE');
    await waitFor(() => expect(getActivities).toHaveBeenCalledWith(42, 'DISTURBANCE_DATE'));
  });

  it('a Map "Y" links to the RESULTS337 live activity map', async () => {
    getActivities.mockResolvedValue({
      ...LIST,
      rows: [row({ activityTreatmentUnitId: 11, map: 'Y' }), row({ activityTreatmentUnitId: 12 })],
    });
    renderTab('/openings/42/activities');
    expect(await screen.findByRole('link', { name: 'Y' })).toHaveAttribute(
      'href',
      '/maps/activity/42/11',
    );
    expect(screen.getAllByRole('link', { name: 'Y' })).toHaveLength(1);
  });

  it('filters by status on the client only', async () => {
    renderTab('/openings/42/activities');
    await screen.findByText('9');
    await userEvent.selectOptions(screen.getByLabelText('Activity Status'), 'PLANNED');
    expect(screen.queryByText('9')).not.toBeInTheDocument();
    expect(screen.getByText('10')).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('Activity Status'), 'COMPLETE');
    expect(screen.getByText('9')).toBeInTheDocument();
    expect(screen.queryByText('10')).not.toBeInTheDocument();
    expect(getActivities).toHaveBeenCalledTimes(1);
  });

  it('shows the message passed by the previous screen (531 Copy Regime)', async () => {
    renderTab({ pathname: '/openings/42/activities', state: { message: 'Copy successful.' } });
    expect(await screen.findByText('Copy successful.')).toBeInTheDocument();
    await screen.findByText('9');
    expect(screen.getByText('Copy successful.')).toBeInTheDocument();
  });

  it('shows the empty state for an empty list', async () => {
    getActivities.mockResolvedValue({ ...LIST, rows: [] });
    renderTab('/openings/42/activities');
    expect(await screen.findByText('No records found')).toBeInTheDocument();
  });

  it('Details opens 316 for DN', async () => {
    renderTab('/openings/42/activities');
    await screen.findByText('9');
    await userEvent.click(screen.getAllByRole('button', { name: 'Details' })[0]);
    expect(where()).toBe('/openings/42/activities/disturbance/9');
  });

  it('Add buttons and Copy Regime navigate', async () => {
    renderTab('/openings/42/activities');
    await screen.findByText('9');
    await userEvent.click(screen.getByRole('button', { name: 'Copy Regime' }));
    expect(where()).toBe('/admin/treatment-regimes?copyToOpening=42');
  });

  it('Add Disturbance goes to 316 new', async () => {
    renderTab('/openings/42/activities');
    await screen.findByText('9');
    await userEvent.click(screen.getByRole('button', { name: 'Add Disturbance' }));
    expect(where()).toBe('/openings/42/activities/disturbance/new');
  });

  it('view-only users get disabled writes and RET hides Delete', async () => {
    renderTab('/openings/42/activities', ['RESULTS315ACTIVITIESACTION']);
    await screen.findByText('9');
    expect(screen.getByRole('button', { name: 'Add Activity' })).toBeDisabled();
    expect(screen.getAllByRole('button', { name: 'Delete' })[0]).toBeDisabled();
  });

  it('RET hides the row Delete', async () => {
    renderTab('/openings/42/activities', ['*'], 'RET');
    await screen.findByText('9');
    expect(screen.queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add Disturbance' })).toBeDisabled();
  });

  it('Delete confirms with the legacy text and sends the row revision', async () => {
    deleteActivity.mockResolvedValue({ ...LIST, rows: [LIST.rows[1]] });
    renderTab('/openings/42/activities');
    await screen.findByText('9');
    await userEvent.click(screen.getAllByRole('button', { name: 'Delete' })[0]);
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('Do you wish to delete this activity?')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    await waitFor(() =>
      expect(deleteActivity).toHaveBeenCalledWith(
        42,
        9,
        expect.objectContaining({ revisionCount: 3 }),
      ),
    );
    expect(await screen.findByText('Delete successful.')).toBeInTheDocument();
  });
});
