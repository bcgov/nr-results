import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import type * as Api from '@/pages/projects/projectsApi';
import type { ProjectRow } from '@/pages/projects/projectsApi';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import OpeningProjectsTab from './OpeningProjectsTab';

const getOpeningProjects = vi.fn();

vi.mock('@/pages/projects/projectsApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  getOpeningProjects: (...a: unknown[]) => getOpeningProjects(...a),
}));

const TOMBSTONE: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42' },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '',
  forestCoverArea: '',
  openingGrossArea: '',
  openCategoryCode: 'FTML',
  openingRevisionCount: 1,
  editEnabled: true,
  canUpdate: false,
};

const ROW: ProjectRow = {
  silvicultureProjectId: 7,
  projectId: 'PL2004DCR0001',
  projectLocation: 'Here',
  distAdminZone: 'A',
  startDate: '2004-05-01',
  completionDate: '',
  projectStatusCode: 'PLN',
  clientNumber: 'ACME',
  clientName: 'ACME FOREST',
  totalBidPrice: '0',
};

const Where: FC = () => <div data-testid="where">{useLocation().pathname}</div>;

function renderTab(actions: string[]) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  const opening = { openingId: 42, tombstone: TOMBSTONE } as unknown as OpeningContextShape;
  return render(
    <MeContext value={me}>
      <OpeningContext value={opening}>
        <MemoryRouter initialEntries={['/openings/42/projects']}>
          <Routes>
            <Route path="/openings/42/projects" element={<OpeningProjectsTab />} />
            <Route path="*" element={<Where />} />
          </Routes>
        </MemoryRouter>
      </OpeningContext>
    </MeContext>,
  );
}

beforeEach(() => getOpeningProjects.mockReset());

describe('OpeningProjectsTab (RESULTS521)', () => {
  it('lists the projects of the opening with Details to RESULTS525', async () => {
    getOpeningProjects.mockResolvedValue([ROW]);
    const user = userEvent.setup();
    renderTab(['RESULTS521OPENINGPROJECTSACTION/Details']);
    expect(await screen.findByText('PL2004DCR0001')).toBeInTheDocument();
    expect(getOpeningProjects).toHaveBeenCalledWith(42);
    await user.click(screen.getByRole('button', { name: 'Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent('/projects/maintain/7');
  });

  it('says so when there are none, and Details needs its action', async () => {
    getOpeningProjects.mockResolvedValue([]);
    renderTab([]);
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    getOpeningProjects.mockResolvedValue([ROW]);
  });

  it('disables Details without the action', async () => {
    getOpeningProjects.mockResolvedValue([ROW]);
    renderTab([]);
    expect(await screen.findByRole('button', { name: 'Details' })).toBeDisabled();
  });
});
