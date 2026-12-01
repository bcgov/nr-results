import { getDefaultNormalizer, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import type * as CommentsApi from '@/pages/opening/comments/commentsApi';

import { CONFIRM_REMOVE_COMPLETED } from './MaintainProjectScreen';
import MaintainProjectRoutes from './MaintainProjectRoutes';
import type * as Api from './projectsApi';
import type { Project, ProjectScreen, ProjectUnit } from './projectsApi';

const getBlankProject = vi.fn();
const getProject = vi.fn();
const lookupProject = vi.fn();
const saveProject = vi.fn();
const deleteProject = vi.fn();
const saveProjectUnit = vi.fn();
const removeProjectUnit = vi.fn();
const assignActivities = vi.fn();
const listComments = vi.fn();

vi.mock('./projectsApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  getBlankProject: (...a: unknown[]) => getBlankProject(...a),
  getProject: (...a: unknown[]) => getProject(...a),
  lookupProject: (...a: unknown[]) => lookupProject(...a),
  saveProject: (...a: unknown[]) => saveProject(...a),
  deleteProject: (...a: unknown[]) => deleteProject(...a),
  saveProjectUnit: (...a: unknown[]) => saveProjectUnit(...a),
  removeProjectUnit: (...a: unknown[]) => removeProjectUnit(...a),
  assignActivities: (...a: unknown[]) => assignActivities(...a),
}));

vi.mock('@/pages/opening/comments/commentsApi', async (orig) => ({
  ...(await orig<typeof CommentsApi>()),
  listComments: (...a: unknown[]) => listComments(...a),
}));

const suggestClients = vi.fn();
vi.mock('@/services/clientSearch', () => ({
  suggestClients: (...a: unknown[]) => suggestClients(...a),
}));

const suggestion = (clientNumber: string, displayName: string) => ({
  clientNumber,
  clientAcronym: null,
  displayClientNumber: clientNumber,
  clientName: displayName,
  legalFirstName: null,
  legalMiddleName: null,
  displayName,
  clientLocnCode: '00',
  clientLocnName: null,
  city: null,
  clientStatusCode: 'ACT',
});

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const PROJECT: Project = {
  silvicultureProjectId: 5,
  projectId: 'PL2020DCR0001',
  projectParseId: 'PL2020DCR',
  silvBaseCode: 'PL',
  fiscalYear: '2020',
  orgUnitNo: '10',
  orgUnitCode: 'DCR',
  projectSequence: '0001',
  projectLocation: 'Here',
  projectStatusCode: 'ACT',
  clientNumber: '00012345',
  clientName: 'ACME',
  startDate: '2020-05-01',
  viewDate: '',
  coordinatorUserid: '',
  totalOverheadCost: '',
  crewContractHireCode: '',
  distAdminZone: '',
  unitBidCode: 'HA',
  projectCommentsInd: 'Y',
  avgUnitCost: '',
  avgUnitBidPrice: '12.5',
  avgLabel: 'Avg Unit Bid Price',
  avgValue: '12.5',
  totalPlannedOnsiteCost: '0',
  totalActualOnsiteCost: '0',
  onSiteCostLabel: 'Total Actual On-Site Cost',
  onSiteCostValue: '0',
  completedArea: '',
  completedTrees: '',
  completedPlots: '',
  remainingArea: '3.5',
  remainingTrees: '',
  remainingPlots: '',
  totalBidPrice: '43.75',
  completionDate: '',
  revisionCount: 3,
};

const unit = (id: number, completion: string): ProjectUnit => ({
  projectUnitId: String(id),
  openingMapsheet: ' 92L 012 0.0  FP1',
  activityTreatmentUnitId: id,
  openingId: 42,
  silvBaseCode: 'PL',
  silvTechniqueCode: 'PL',
  silvMethodCode: 'HAND',
  distAdminZone: '',
  treatmentAmount: '3.5',
  unitBidPrice: '12.50',
  completionDate: completion,
  actualTreatmentCost: '',
  atuRevisionCount: 4,
});

const SCREEN: ProjectScreen = {
  project: PROJECT,
  units: [unit(100, ''), unit(101, '2021-01-01')],
  userPermission: true,
  projectView: false,
  messages: [],
};

const BLANK: ProjectScreen = {
  project: null,
  units: [],
  userPermission: true,
  projectView: false,
  messages: [],
};

const A = 'RESULTS525MAINTAINPROJECTACTION';
const UPDATE = [
  A,
  ...[
    'Go',
    'Save',
    'Add New',
    'Delete',
    'Add Activity',
    'Save Update',
    'Update',
    'Remove',
    'Details',
    'Comment',
    'Cancel',
  ].map((b) => `${A}/${b}`),
  'RESULTS131COMMENTLISTACTION',
  'RESULTS131COMMENTLISTACTION/Go',
];

const Where: FC = () => {
  const l = useLocation();
  return <div data-testid="where">{l.pathname}</div>;
};

function renderAt(path: string, actions = UPDATE, who: Partial<Me> = {}) {
  const me: MeContextShape = {
    me: {
      ministry: true,
      roles: ['RESULTS_PROJECT_UPDATE'],
      orgLevel: 'D',
      orgUnitNo: 10,
      ...who,
    } as Me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MeContext value={me}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/projects/maintain/*" element={<MaintainProjectRoutes />} />
          <Route path="*" element={<Where />} />
        </Routes>
        <Where />
      </MemoryRouter>
    </MeContext>,
  );
}

beforeEach(() => {
  Element.prototype.scrollIntoView ??= vi.fn();
  for (const f of [
    getBlankProject,
    getProject,
    lookupProject,
    saveProject,
    deleteProject,
    saveProjectUnit,
    removeProjectUnit,
    assignActivities,
    listComments,
  ])
    f.mockReset();
  getProject.mockResolvedValue(SCREEN);
  getBlankProject.mockResolvedValue(BLANK);
});

describe('MaintainProjectRoutes (RESULTS525)', () => {
  it('shows the project, its figures and units; Delete is off with units', async () => {
    renderAt('/projects/maintain/5');
    expect(await screen.findByTestId('proj525-parse-id')).toHaveTextContent('PL2020DCR');
    expect(screen.getByLabelText('Sequence')).toHaveValue('0001');
    expect(screen.getByText('Avg Unit Bid Price')).toBeInTheDocument();
    expect(screen.getByText('2', { selector: 'strong' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
    expect(screen.getByLabelText('Org Unit')).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Add Activity' })).toBeEnabled();
  });

  it('saves with the loaded revision and shows the legacy message', async () => {
    saveProject.mockResolvedValue({
      ...SCREEN,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    const user = userEvent.setup();
    renderAt('/projects/maintain/5');
    const location = await screen.findByLabelText('Location');
    await user.clear(location);
    await user.type(location, 'There');
    await user.click(screen.getByRole('button', { name: 'Save' }));
    expect(saveProject).toHaveBeenCalledWith(
      5,
      expect.objectContaining({ projectLocation: 'There', revisionCount: 3, orgUnitNo: '10' }),
    );
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
  });

  it('the Contractor type-ahead shows the client and saves a picked one', async () => {
    saveProject.mockResolvedValue(SCREEN);
    suggestClients.mockResolvedValue([suggestion('00099999', 'OTHER CO')]);
    const user = userEvent.setup();
    renderAt('/projects/maintain/5');
    const contractor = () => screen.getByRole('combobox', { name: 'Contractor' });
    await waitFor(() => expect(contractor()).toHaveValue('00012345 — ACME'));
    await user.clear(contractor());
    await user.type(contractor(), 'oth');
    await user.click(await screen.findByText('00099999 — OTHER CO'));
    await waitFor(() => expect(contractor()).toHaveValue('00099999 — OTHER CO'));
    await user.click(screen.getByRole('button', { name: 'Save' }));
    expect(saveProject).toHaveBeenCalledWith(
      5,
      expect.objectContaining({ clientNumber: '00099999' }),
    );
  });

  it('without project update a picked contractor other than the current one is refused', async () => {
    suggestClients.mockResolvedValue([suggestion('00099999', 'OTHER CO')]);
    const user = userEvent.setup();
    renderAt('/projects/maintain/5', UPDATE, { ministry: false, roles: ['RESULTS_SUBMITTER'] });
    const contractor = () => screen.getByRole('combobox', { name: 'Contractor' });
    await waitFor(() => expect(contractor()).toHaveValue('00012345 — ACME'));
    await user.clear(contractor());
    await user.type(contractor(), 'oth');
    await user.click(await screen.findByText('00099999 — OTHER CO'));
    await waitFor(() => expect(contractor()).toHaveValue('00012345 — ACME'));
  });

  it('a new project saves without an id and opens it', async () => {
    saveProject.mockResolvedValue({
      ...SCREEN,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    const user = userEvent.setup();
    renderAt('/projects/maintain/new');
    await user.type(await screen.findByLabelText('Sequence'), '0002');
    await user.click(screen.getByRole('button', { name: 'Save' }));
    expect(saveProject).toHaveBeenCalledWith(
      null,
      expect.objectContaining({ projectSequence: '0002', orgUnitNo: '10', revisionCount: null }),
    );
    await waitFor(() =>
      expect(screen.getAllByTestId('where').at(-1)).toHaveTextContent('/projects/maintain/5'),
    );
  });

  it('Add New is disabled for project viewers', async () => {
    getBlankProject.mockResolvedValue({ ...BLANK, projectView: true });
    renderAt('/projects/maintain');
    expect(await screen.findByRole('button', { name: 'Add New' })).toBeDisabled();
  });

  it('updates a unit bid price through the edit row', async () => {
    saveProjectUnit.mockResolvedValue(SCREEN);
    const user = userEvent.setup();
    renderAt('/projects/maintain/5');
    await screen.findByTestId('proj525-parse-id');
    await user.click(screen.getAllByRole('button', { name: 'Update' })[0]);
    const row = screen.getByTestId('proj525-edit-row');
    const price = within(row).getByLabelText('Unit Bid Price');
    await user.clear(price);
    await user.type(price, '15');
    await user.click(within(row).getByRole('button', { name: 'Save' }));
    expect(saveProjectUnit).toHaveBeenCalledWith(5, 100, '15', 4);
  });

  it('removing a completed activity asks first', async () => {
    removeProjectUnit.mockResolvedValue(SCREEN);
    const user = userEvent.setup();
    renderAt('/projects/maintain/5');
    await screen.findByTestId('proj525-parse-id');
    await user.click(screen.getAllByRole('button', { name: 'Remove' })[1]);
    expect(
      screen.getByText(CONFIRM_REMOVE_COMPLETED, {
        normalizer: getDefaultNormalizer({ collapseWhitespace: false }),
      }),
    ).toBeInTheDocument();
    expect(removeProjectUnit).not.toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: 'OK' }));
    expect(removeProjectUnit).toHaveBeenCalledWith(5, 101, 4);
    await user.click(screen.getAllByRole('button', { name: 'Remove' })[0]);
    expect(removeProjectUnit).toHaveBeenCalledWith(5, 100, 4);
  });

  it('Go looks the project up by its Project ID', async () => {
    lookupProject.mockResolvedValue({
      ...SCREEN,
      project: { ...PROJECT, silvicultureProjectId: 9 },
    });
    const user = userEvent.setup();
    renderAt('/projects/maintain');
    await user.type(await screen.findByLabelText('Project ID'), 'pl2020dcr0009');
    await user.click(screen.getByRole('button', { name: 'Go' }));
    expect(lookupProject).toHaveBeenCalledWith('PL2020DCR0009');
    await waitFor(() =>
      expect(screen.getAllByTestId('where').at(-1)).toHaveTextContent('/projects/maintain/9'),
    );
  });

  it('opens the project comments with the PROJ owner', async () => {
    listComments.mockResolvedValue({
      header: {
        orgDescription: 'DCR',
        clientNumber: '00012345',
        clientLocn: '',
        clientName: 'ACME',
        openingId: '',
        openingNo: '',
        forestFileId: '',
        cuttingPermitId: '',
        cutBlockId: '',
        openCategory: '',
        status: 'Active',
        openingLocnName: '',
        standardsUnitId: '',
        projectId: 'PL2020DCR0001',
      },
      source: 'PROJ',
      type: null,
      statusLocked: false,
      rows: [],
    });
    const user = userEvent.setup();
    renderAt('/projects/maintain/5');
    await screen.findByTestId('proj525-parse-id');
    await user.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() =>
      expect(listComments).toHaveBeenCalledWith(
        5,
        { source: 'PROJ', silvicultureProjectId: 5 },
        null,
      ),
    );
    expect(await screen.findByText('PL2020DCR0001')).toBeInTheDocument();
  });
});
