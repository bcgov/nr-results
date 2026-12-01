import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import type * as ClientSearchModule from '@/services/clientSearch';
import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import ProjectLookupModal from './ProjectLookupModal';
import ProjectSearchPanel from './ProjectSearchPanel';
import type * as Api from './projectsApi';
import type { ProjectRow } from './projectsApi';

const searchProjects = vi.fn();
const getProjectSearchDefaults = vi.fn();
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

vi.mock('./projectsApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  searchProjects: (...a: unknown[]) => searchProjects(...a),
  getProjectSearchDefaults: (...a: unknown[]) => getProjectSearchDefaults(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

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
  totalBidPrice: '1200.5',
};

const page = (rows: ProjectRow[], messages: { kind: 'INFO'; text: string }[] = []) => ({
  content: rows,
  page: 0,
  size: Math.max(1, rows.length),
  totalElements: rows.length,
  messages,
});

const ALL = [
  'RESULTS520PROJECTSSEARCHACTION',
  'RESULTS520PROJECTSSEARCHACTION/Search',
  'RESULTS520PROJECTSSEARCHACTION/Clear',
  'RESULTS520PROJECTSSEARCHACTION/Add New',
  'RESULTS520PROJECTSSEARCHACTION/Details',
  'RESULTS520PROJECTSSEARCHACTION/Select',
  'RESULTS520PROJECTSSEARCHACTION/searchClient',
];

const Where: FC = () => <div data-testid="where">{useLocation().pathname}</div>;

const UPDATER = { ministry: true, roles: ['RESULTS_PROJECT_UPDATE'], orgLevel: 'D', orgUnitNo: 10 };

function renderWith(ui: React.ReactNode, actions = ALL, who: Partial<Me> = UPDATER) {
  const me: MeContextShape = {
    me: who as Me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MeContext value={me}>
      <MemoryRouter initialEntries={['/projects/search']}>
        <Routes>
          <Route path="/projects/search" element={ui} />
          <Route path="*" element={<Where />} />
        </Routes>
      </MemoryRouter>
    </MeContext>,
  );
}

beforeEach(() => {
  // jsdom has no scrollIntoView; Carbon's ComposedModal calls it on blur.
  Element.prototype.scrollIntoView ??= vi.fn();
  searchProjects.mockReset();
  getProjectSearchDefaults.mockReset();
  getProjectSearchDefaults.mockResolvedValue({ orgUnitNo: '10', projectStatusCode: 'PLN' });
  sessionStorage.clear();
});

describe('ProjectSearchPanel (RESULTS520)', () => {
  it('searches and opens RESULTS525 from Details', async () => {
    searchProjects.mockResolvedValue(page([ROW]));
    const user = userEvent.setup();
    renderWith(<ProjectSearchPanel />);
    await user.type(screen.getByLabelText('Project Id'), 'PL2004DCR0001');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchProjects).toHaveBeenCalledWith(
      expect.objectContaining({ searchProjectId: 'PL2004DCR0001', dateSearchType: 'START' }),
      0,
    );
    expect(await screen.findByText('ACME FOREST')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent('/projects/maintain/7');
  });

  it('takes a picked Contractor (client number only) for a project-update user', async () => {
    suggestClients.mockResolvedValue([client('00012345', 'ACME FOREST', '00')]);
    searchProjects.mockResolvedValue(page([]));
    const user = userEvent.setup();
    renderWith(<ProjectSearchPanel />);
    const box = screen.getByRole('combobox', { name: 'Contractor' });
    await user.type(box, 'acm');
    // One entry per client: the criterion has no location.
    await user.click(await screen.findByText('00012345 — ACME FOREST'));
    expect(box).toHaveValue('00012345 — ACME FOREST');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchProjects).toHaveBeenCalledWith(
      expect.objectContaining({ clientNumber: '00012345' }),
      0,
    );
  });

  it('ignores a picked Contractor for other users (processClientSearchResults)', async () => {
    suggestClients.mockResolvedValue([client('00012345', 'ACME FOREST', '00')]);
    searchProjects.mockResolvedValue(page([]));
    const user = userEvent.setup();
    renderWith(<ProjectSearchPanel />, ALL, { ministry: false, roles: [] });
    const box = screen.getByRole('combobox', { name: 'Contractor' });
    await user.type(box, 'acm');
    await user.click(await screen.findByText('00012345 — ACME FOREST'));
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchProjects).toHaveBeenLastCalledWith(
      expect.objectContaining({ clientNumber: '' }),
      0,
    );
  });

  it('starts blank and applies the defaults on Clear', async () => {
    const user = userEvent.setup();
    renderWith(<ProjectSearchPanel />);
    expect(getProjectSearchDefaults).not.toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: 'Clear' }));
    await waitFor(() => expect(getProjectSearchDefaults).toHaveBeenCalled());
    searchProjects.mockResolvedValue(page([]));
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchProjects).toHaveBeenCalledWith(
      expect.objectContaining({ orgUnitNo: '10', projectStatusCode: 'PLN' }),
      0,
    );
  });

  it('shows the legacy rule messages', async () => {
    searchProjects.mockRejectedValue(
      new ApiRuleFailure(
        'Validation failed',
        [
          {
            key: 'sil.error.usr.required',
            severity: 'ERROR',
            message:
              'Project ID, Client Number or Org Unit and one other search criteria is mandatory.',
          },
        ],
        422,
      ),
    );
    const user = userEvent.setup();
    renderWith(<ProjectSearchPanel />);
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(
      await screen.findByText(
        'Project ID, Client Number or Org Unit and one other search criteria is mandatory.',
      ),
    ).toBeInTheDocument();
  });

  it('Add New needs its action', () => {
    renderWith(
      <ProjectSearchPanel />,
      ALL.filter((a) => !a.endsWith('Add New')),
    );
    expect(screen.getByRole('button', { name: 'Add New' })).toBeDisabled();
  });
});

describe('ProjectLookupModal (RESULTS317 searchProjectId)', () => {
  it('pre-fills the base and project id under the defaults and returns the selected row', async () => {
    searchProjects.mockResolvedValue(page([ROW]));
    const onSelect = vi.fn();
    const user = userEvent.setup();
    renderWith(<ProjectLookupModal silvBaseCode="PL" projectId="PL2004" onSelect={onSelect} />);
    await user.click(screen.getByRole('button', { name: 'Search for a project' }));
    await waitFor(() => expect(getProjectSearchDefaults).toHaveBeenCalled());
    await waitFor(() => expect(screen.getByLabelText('Project Id')).toHaveValue('PL2004'));
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchProjects).toHaveBeenCalledWith(
      expect.objectContaining({
        projectTypeCode: 'PL',
        searchProjectId: 'PL2004',
        orgUnitNo: '10',
        projectStatusCode: 'PLN',
      }),
      0,
    );
    await user.click(await screen.findByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith(ROW);
    expect(screen.queryByRole('button', { name: 'Details' })).not.toBeInTheDocument();
  });
});
