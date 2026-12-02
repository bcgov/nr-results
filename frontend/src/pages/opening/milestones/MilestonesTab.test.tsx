import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import { AUTHORIZATION_TEXT, UNDECLARE_REQUIRED, UNDECLARE_TOO_LONG } from './MilestoneModals';
import type * as MilestonesApiModule from './milestonesApi';
import { TOKEN_KEY, type MilestoneRow, type MilestonesScreen } from './milestonesApi';
import MilestonesTab, { SAVE_SUCCESS } from './MilestonesTab';

const getMilestones = vi.fn();
const declareMilestone = vi.fn();
const undeclareMilestone = vi.fn();
const authorizeMilestones = vi.fn();

vi.mock('./milestonesApi', async (orig) => ({
  ...(await orig<typeof MilestonesApiModule>()),
  getMilestones: (...a: unknown[]) => getMilestones(...a),
  declareMilestone: (...a: unknown[]) => declareMilestone(...a),
  undeclareMilestone: (...a: unknown[]) => undeclareMilestone(...a),
  authorizeMilestones: (...a: unknown[]) => authorizeMilestones(...a),
}));

const tombstone: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42', forestFileId: 'A12345' },
  openingStatusCode: 'APP',
  openingStatusDesc: '',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '',
  forestCoverArea: '',
  openingGrossArea: '',
  openCategoryCode: 'FTML',
  openingRevisionCount: 7,
  editEnabled: true,
  canUpdate: true,
};

const row = (type: string, su: string, over: Partial<MilestoneRow> = {}): MilestoneRow => ({
  stockingStandardUnitId: 5,
  standardsUnitId: su,
  netArea: '12.5',
  silvMilestoneType: type,
  silvMilestone: type === 'FG' ? 'Free Growing' : 'Post Harvest',
  earlyOffsetYears: '12',
  lateOffsetYears: '20',
  dueEarlyDate: '',
  dueLateDate: '2030-01',
  dueEarly: '12',
  dueLate: '2030-01',
  declaredDate: '',
  declaredUserid: '',
  submissionDate: '',
  extentFeasibleDeclaredInd: 'N',
  commentInd: 'No',
  updateFcExistInd: 'Y',
  revisionCount: 3,
  updateEnabled: true,
  undeclareEnabled: false,
  comments: [],
  ...over,
});

const data = (rows: MilestoneRow[], over: Partial<MilestonesScreen> = {}): MilestonesScreen => ({
  openingId: 42,
  complianceDateInd: 'HARVEST',
  saveAllowed: true,
  declaredDateDisabled: false,
  rows,
  ...over,
});

const KEY_CHECK = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

function renderTab() {
  const reload = vi.fn(async () => undefined);
  const me: MeContextShape = {
    me: { userId: 'IDIR\\ME' } as Me,
    isLoading: false,
    error: null,
    can: () => true,
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone,
    loading: false,
    failure: null,
    tab: undefined,
    editEnabled: true,
    revisionCount: 7,
    saveEnabled: () => true,
    keyCheck: () => KEY_CHECK,
    reload,
  } as unknown as OpeningContextShape;
  render(
    <MeContext value={me}>
      <NotificationProvider>
        <UnsavedChangesProvider>
          <OpeningContext value={opening}>
            <MilestonesTab />
          </OpeningContext>
        </UnsavedChangesProvider>
      </NotificationProvider>
    </MeContext>,
  );
  return { reload };
}

const tab = () => within(document.querySelector('.milestones') as HTMLElement);
const gridRow = (text: string) => screen.getByText(text).closest('tr') as HTMLElement;

describe('RESULTS325 Milestones', () => {
  beforeEach(() => {
    getMilestones.mockReset();
    declareMilestone.mockReset();
    undeclareMilestone.mockReset();
    authorizeMilestones.mockReset();
    sessionStorage.clear();
  });

  it('lists the milestones 20 per page with the compliance date indicator', async () => {
    getMilestones.mockResolvedValue(
      data(Array.from({ length: 21 }, (_, i) => row('PH', `SU${i + 1}`))),
    );
    renderTab();
    expect(await screen.findByText('SU1')).toBeInTheDocument();
    expect(getMilestones).toHaveBeenCalledWith(42);
    expect(screen.getByText('HARVEST')).toBeInTheDocument();
    expect(screen.getByText('Page 1 of 2')).toBeInTheDocument();
    expect(screen.queryByText('SU21')).not.toBeInTheDocument();
    await userEvent.click(tab().getByRole('button', { name: '>|' }));
    expect(screen.getByText('SU21')).toBeInTheDocument();
  });

  it('shows the empty state when the opening has no SU', async () => {
    getMilestones.mockResolvedValue(data([]));
    renderTab();
    expect(await screen.findByText('No records found')).toBeInTheDocument();
  });

  it('asks RESULTS326 on Update, then remembers the authorization for the session', async () => {
    getMilestones.mockResolvedValue(data([row('FG', 'A1')]));
    authorizeMilestones.mockResolvedValue({
      openingId: '42',
      licenceNumber: 'A12345',
      userId: 'IDIR\\ME',
    });
    renderTab();
    await screen.findByText('A1');
    expect(tab().getByRole('button', { name: 'Save' })).toBeDisabled();

    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Update' }));
    expect(screen.getByText(AUTHORIZATION_TEXT)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Not Authorized' }));
    expect(authorizeMilestones).not.toHaveBeenCalled();
    expect(tab().getByRole('button', { name: 'Save' })).toBeDisabled();

    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Update' }));
    await userEvent.click(screen.getByRole('button', { name: 'Authorized' }));
    await waitFor(() => expect(tab().getByRole('button', { name: 'Save' })).toBeEnabled());
    expect(JSON.parse(sessionStorage.getItem(TOKEN_KEY) ?? '{}')).toEqual({
      openingId: '42',
      licenceNumber: 'A12345',
      userId: 'IDIR\\ME',
    });
    // DEP only for Free Growing.
    expect(screen.getByRole('radio', { name: 'Yes' })).toBeInTheDocument();

    // Token present: no second prompt.
    await userEvent.click(tab().getByRole('button', { name: 'Cancel' }));
    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Update' }));
    expect(screen.queryByText(AUTHORIZATION_TEXT)).not.toBeInTheDocument();
    expect(authorizeMilestones).toHaveBeenCalledTimes(1);
  });

  it('saves the declaration with DEP and a new comment, then shows "Save successful."', async () => {
    sessionStorage.setItem(
      TOKEN_KEY,
      JSON.stringify({ openingId: '42', licenceNumber: 'A12345', userId: 'IDIR\\ME' }),
    );
    getMilestones.mockResolvedValue(data([row('FG', 'A1')]));
    declareMilestone.mockResolvedValue(data([row('FG', 'A1', { declaredDate: '2026-01-02' })]));
    const { reload } = renderTab();
    await screen.findByText('A1');
    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Update' }));
    await userEvent.type(screen.getByLabelText('Declared Date (YYYY-MM-DD)'), '2026-01-02');
    await userEvent.click(screen.getByRole('radio', { name: 'Yes' }));
    await userEvent.click(tab().getByRole('button', { name: 'No' }));
    const comment = await screen.findByLabelText('Comment');
    await userEvent.type(comment, 'Declared after survey');
    const popup = screen.getByText('View Comments').closest('.cds--modal') as HTMLElement;
    await userEvent.click(within(popup).getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(screen.queryByText('View Comments')).not.toBeInTheDocument());
    await userEvent.click(tab().getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(declareMilestone).toHaveBeenCalled());
    expect(declareMilestone).toHaveBeenCalledWith(42, {
      keyCheck: KEY_CHECK,
      openingRevisionCount: 7,
      stockingStandardUnitId: 5,
      silvMilestoneType: 'FG',
      revisionCount: 3,
      declaredDate: '2026-01-02',
      extentFeasibleDeclaredInd: 'Y',
      authorized: true,
      comments: [{ commentId: null, revisionCount: null, commentText: 'Declared after survey' }],
    });
    expect(await screen.findByText(SAVE_SUCCESS)).toBeInTheDocument();
    expect(reload).toHaveBeenCalled();
  });

  it('shows a 422 inline at the Declared Date', async () => {
    sessionStorage.setItem(
      TOKEN_KEY,
      JSON.stringify({ openingId: '42', licenceNumber: 'A12345', userId: 'IDIR\\ME' }),
    );
    getMilestones.mockResolvedValue(data([row('PH', 'A1')]));
    declareMilestone.mockRejectedValue(
      new ApiRuleFailure(
        'Validation failed',
        [
          {
            key: 'sil.error.usr.field.lessthanequal',
            severity: 'ERROR',
            field: 'declaredDate',
            message: "Declared Date must be less than or equal to Today's Date.",
          },
        ],
        422,
      ),
    );
    renderTab();
    await screen.findByText('A1');
    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Update' }));
    await userEvent.type(screen.getByLabelText('Declared Date (YYYY-MM-DD)'), '2099-01-01');
    await userEvent.click(tab().getByRole('button', { name: 'Save' }));
    // On the field, and in the error snackbar.
    await waitFor(() =>
      expect(
        screen.getAllByText("Declared Date must be less than or equal to Today's Date."),
      ).toHaveLength(2),
    );
    expect(document.querySelector('.cds--toast-notification')).toHaveTextContent(
      'Please correct the following',
    );
    // The edit area is kept as typed.
    expect(screen.getByLabelText('Declared Date (YYYY-MM-DD)')).toHaveValue('2099-01-01');
  });

  it('shows saved comments read-only from the grid', async () => {
    getMilestones.mockResolvedValue(
      data([
        row('PH', 'A1', {
          commentInd: 'Yes',
          comments: [
            {
              commentId: 9,
              commentDate: '2020-01-02',
              commentText: 'old note',
              updateUserid: 'IDIR\\X',
              revisionCount: 1,
            },
          ],
        }),
      ]),
    );
    renderTab();
    await screen.findByText('A1');
    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Yes' }));
    expect(screen.getByRole('tab', { name: '2020-01-02' })).toBeInTheDocument();
    expect(screen.getByLabelText('Comment')).toHaveValue('old note');
    expect(screen.getByLabelText('Comment')).toHaveAttribute('readonly');
    expect(screen.getByText('Comment entered by: IDIR\\X')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Add New' })).not.toBeInTheDocument();
  });

  it('undeclares with a reason, with the legacy required and truncate prompts', async () => {
    getMilestones.mockResolvedValue(
      data([
        row('FG', 'A1', {
          declaredDate: '2020-01-01',
          declaredUserid: 'IDIR\\X',
          undeclareEnabled: true,
        }),
      ]),
    );
    undeclareMilestone.mockResolvedValue(data([row('FG', 'A1')]));
    renderTab();
    await screen.findByText('A1');
    await userEvent.click(within(gridRow('A1')).getByRole('button', { name: 'Undeclare' }));
    const modal = screen
      .getByText('RESULTS 325 - Milestone - Undeclare Reason')
      .closest('.cds--modal') as HTMLElement;
    await userEvent.click(within(modal).getByRole('button', { name: 'Save' }));
    expect(screen.getByText(UNDECLARE_REQUIRED)).toBeInTheDocument();

    const long = 'x'.repeat(1985);
    const area = within(modal).getByLabelText('Undeclare reason');
    await userEvent.click(area);
    await userEvent.paste(long);
    await userEvent.click(within(modal).getByRole('button', { name: 'Save' }));
    expect(screen.getByText(UNDECLARE_TOO_LONG)).toBeInTheDocument();
    await userEvent.click(within(modal).getByRole('button', { name: 'OK' }));
    await waitFor(() => expect(undeclareMilestone).toHaveBeenCalled());
    expect(undeclareMilestone).toHaveBeenCalledWith(42, {
      keyCheck: KEY_CHECK,
      openingRevisionCount: 7,
      stockingStandardUnitId: 5,
      silvMilestoneType: 'FG',
      revisionCount: 3,
      undeclareReason: 'x'.repeat(1980),
    });
    expect(await screen.findByText(SAVE_SUCCESS)).toBeInTheDocument();
  });

  it('disables the row buttons the server disabled', async () => {
    getMilestones.mockResolvedValue(
      data([row('NR', 'A1', { updateEnabled: false, undeclareEnabled: false })], {
        saveAllowed: false,
      }),
    );
    renderTab();
    await screen.findByText('A1');
    expect(within(gridRow('A1')).getByRole('button', { name: 'Update' })).toBeDisabled();
    expect(within(gridRow('A1')).getByRole('button', { name: 'Undeclare' })).toBeDisabled();
  });
});
