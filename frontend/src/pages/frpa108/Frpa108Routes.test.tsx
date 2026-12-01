import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import type * as Api from './frpa108Api';
import type { Application, Frpa108View } from './frpa108Api';
import Frpa108Routes from './Frpa108Routes';
import { A, CONFIRM_PRE_APPROVE } from './frpa108Rules';

const getFrpa108 = vi.fn();
const searchOpening = vi.fn();
const saveApplication = vi.fn();
const submitApplication = vi.fn();
const approveApplication = vi.fn();
const notApproveApplication = vi.fn();
const preApproveApplication = vi.fn();

vi.mock('./frpa108Api', async (orig) => ({
  ...(await orig<typeof Api>()),
  getFrpa108: (...a: unknown[]) => getFrpa108(...a),
  searchOpening: (...a: unknown[]) => searchOpening(...a),
  saveApplication: (...a: unknown[]) => saveApplication(...a),
  submitApplication: (...a: unknown[]) => submitApplication(...a),
  approveApplication: (...a: unknown[]) => approveApplication(...a),
  notApproveApplication: (...a: unknown[]) => notApproveApplication(...a),
  preApproveApplication: (...a: unknown[]) => preApproveApplication(...a),
}));

vi.mock('@/services/codeLists', () => ({ getCodeList: () => Promise.resolve([]) }));

const TOMBSTONE: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42' },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '20.0',
  forestCoverArea: '',
  openingGrossArea: '',
  openCategoryCode: '',
  openingRevisionCount: 3,
  editEnabled: true,
  canUpdate: true,
};

const APP: Application = {
  applicationId: 7,
  applicationNo: 1,
  statusCode: 'DFT',
  statusDesc: 'Draft',
  disturbance: {
    activityTreatmentUnitId: 900,
    baseCode: 'DN',
    techniqueCode: '',
    disturbanceDesc: 'Fire',
    systemCode: '',
    variantCode: '',
    phaseCode: '',
    startDate: '2020-01-01',
    completionDate: '2020-02-01',
    area: '12',
    mapImageId: null,
  },
  preEventForestCoverDate: '2019-01-01',
  postEventForestCoverDate: '2021-01-01',
  amendmentOpeningId: null,
  openingAmendmentNumber: null,
  obligationReliefInd: 'N',
  obligationMetInd: 'Y',
  causeDamageInd: 'N',
  officiallyInducedErrorInd: 'N',
  dueDiligenceInd: 'N',
  authorizationCheckedInd: 'Y',
  submittedDate: '',
  submittedByUserid: '',
  approvedDate: '',
  approvedByUserid: '',
  rejectComment: '',
  revisionCount: 3,
  regimes: [],
  attachments: [],
};

function view(patch: Partial<Frpa108View> = {}): Frpa108View {
  return {
    tombstone: TOMBSTONE,
    application: APP,
    numberOfApps: 2,
    selectedRecord: 1,
    amendmentOpeningId: null,
    amendmentNumber: null,
    disturbances: [{ code: '900', description: '900 - F - CC - 2020-01-01 - 12' }],
    forestCoverDates: [
      { code: '2019-01-01', description: '2019-01-01' },
      { code: '2021-01-01', description: '2021-01-01' },
    ],
    amendedSus: [],
    preApproval: null,
    buttons: {
      maintain: true,
      save: true,
      submit: true,
      saveActivity: true,
      approve: false,
      notApprove: false,
      preApproveVisible: false,
    },
    messages: [],
    ...patch,
  };
}

function renderAt(url: string, actions: string[]) {
  const me: Me = {
    userId: 'BCEID\\LIC',
    displayName: 'Lic',
    identityProvider: 'BCEID',
    effectiveRole: 'RESULTS_DECLARATION',
    roles: ['RESULTS_DECLARATION'],
    ministry: false,
    orgUnitNo: null,
    orgLevel: '',
    clientNumber: '00001',
    clientNumbers: ['00001'],
    actions,
  };
  const ctx: MeContextShape = {
    me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MeContext value={ctx}>
      <MemoryRouter initialEntries={[url]}>
        <Routes>
          <Route path="/submission/frpa-108/*" element={<Frpa108Routes />} />
          <Route path="/inbox" element={<p>Inbox page</p>} />
        </Routes>
      </MemoryRouter>
    </MeContext>,
  );
}

const ALL = Object.values(A);
const actions = () => within(screen.getByTestId('frpa108-actions'));

describe('RESULTS108 FRPA application', () => {
  beforeEach(() => vi.clearAllMocks());

  it('shows the criteria only on a menu pick, and Go loads the opening', async () => {
    searchOpening.mockResolvedValue(TOMBSTONE);
    getFrpa108.mockResolvedValue(view());
    renderAt('/submission/frpa-108', ALL);
    expect(screen.queryByText('FRPA Application')).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Opening Id'), '42');
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    await waitFor(() => expect(getFrpa108).toHaveBeenCalledWith(42, { applicationId: null }));
    expect(await screen.findByTestId('frpa108-status')).toHaveTextContent('DFT - Draft');
  });

  it('saves the application with the form values and shows the confirmation', async () => {
    getFrpa108.mockResolvedValue(view());
    saveApplication.mockResolvedValue(
      view({ messages: [{ kind: 'INFO', text: 'Save successful.' }] }),
    );
    renderAt('/submission/frpa-108?openingId=42', ALL);
    await screen.findByTestId('frpa108-status');
    await userEvent.click(screen.getByLabelText(/significant extra expense/));
    await userEvent.click(actions().getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(saveApplication).toHaveBeenCalled());
    const [openingId, req] = saveApplication.mock.calls[0] as [number, Api.SaveRequest];
    expect(openingId).toBe(42);
    expect(req).toMatchObject({
      applicationId: 7,
      revisionCount: 3,
      disAtuId: '900',
      obligationMetInd: 'N',
      authorizationCheckedInd: 'Y',
    });
    expect(req.keyCheck?.openingId).toBe(42);
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
  });

  it('disables Save / Submit / Delete by the server rules and the WebADE actions', async () => {
    getFrpa108.mockResolvedValue(
      view({
        buttons: {
          maintain: false,
          save: false,
          submit: false,
          saveActivity: false,
          approve: false,
          notApprove: false,
          preApproveVisible: false,
        },
      }),
    );
    renderAt('/submission/frpa-108?openingId=42', ALL);
    await screen.findByTestId('frpa108-status');
    expect(actions().getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(actions().getByRole('button', { name: 'Submit' })).toBeDisabled();
    expect(actions().getByRole('button', { name: 'Delete' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Save Activity' })).toBeDisabled();
  });

  it('opens in approve/reject mode from the inbox', async () => {
    const submitted = { ...APP, statusCode: 'SUB', statusDesc: 'Submitted' };
    getFrpa108.mockResolvedValue(
      view({
        application: submitted,
        buttons: {
          maintain: true,
          save: false,
          submit: false,
          saveActivity: false,
          approve: true,
          notApprove: true,
          preApproveVisible: false,
        },
      }),
    );
    approveApplication.mockResolvedValue(
      view({ application: { ...submitted, statusCode: 'APP' } }),
    );
    renderAt('/submission/frpa-108?openingId=42&applicationId=7', ALL);
    await screen.findByTestId('frpa108-status');
    expect(getFrpa108).toHaveBeenCalledWith(42, { applicationId: 7 });
    expect(actions().queryByRole('button', { name: 'Save' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add New' })).toBeDisabled();
    expect(screen.getByLabelText('Application Rejection Reason')).toBeEnabled();
    await userEvent.click(actions().getByRole('button', { name: 'Approve' }));
    await waitFor(() =>
      expect(approveApplication).toHaveBeenCalledWith(
        42,
        7,
        3,
        expect.objectContaining({ openingId: 42 }),
      ),
    );
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    expect(await screen.findByText('Inbox page')).toBeInTheDocument();
  });

  it('pre-approves with the previewer comment', async () => {
    getFrpa108.mockResolvedValue(
      view({
        application: { ...APP, statusCode: 'SUB', statusDesc: 'Submitted' },
        buttons: {
          maintain: false,
          save: false,
          submit: false,
          saveActivity: false,
          approve: false,
          notApprove: true,
          preApproveVisible: true,
        },
      }),
    );
    preApproveApplication.mockResolvedValue(view());
    renderAt('/submission/frpa-108?openingId=42&applicationId=7', ALL);
    await userEvent.click(await screen.findByRole('button', { name: 'Pre-Approve' }));
    expect(actions().queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument();
    expect(screen.getByText(CONFIRM_PRE_APPROVE)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Comment'), 'Looks fine');
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(preApproveApplication).toHaveBeenCalledWith(42, 7, 'Looks fine'));
  });
});
