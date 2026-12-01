import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import type * as MultiTenureApiModule from './multiTenureApi';
import type { MultiTenure, TenureRow } from './multiTenureApi';
import MultiTenureScreen, {
  CANCEL,
  CONFIRM_DELETE,
  DELETE,
  DELETE_SUCCESS,
  SAVE,
  SAVE_SUCCESS,
  SCREEN,
  UPDATE,
} from './MultiTenureScreen';

const getTenures = vi.fn();
const saveTenure = vi.fn();
const deleteTenure = vi.fn();

vi.mock('./multiTenureApi', async (orig) => ({
  ...(await orig<typeof MultiTenureApiModule>()),
  getTenures: (...a: unknown[]) => getTenures(...a),
  saveTenure: (...a: unknown[]) => saveTenure(...a),
  deleteTenure: (...a: unknown[]) => deleteTenure(...a),
}));

const tombstone = (status = 'APP', editEnabled = true): Tombstone => ({
  keys: { ...EMPTY_KEYS, openingId: '42' },
  openingStatusCode: status,
  openingStatusDesc: '',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '',
  forestCoverArea: '',
  openingGrossArea: '',
  openCategoryCode: 'FTML',
  openingRevisionCount: 1,
  editEnabled,
  canUpdate: true,
});

const row = (id: number, ff: string, cb: string, ind: string): TenureRow => ({
  cutBlockOpenAdminId: id,
  forestFileId: ff,
  cuttingPermitId: '',
  cutBlockId: cb,
  timberMark: 'TM1',
  plannedGrossBlockArea: '12.5',
  plannedNetBlockArea: '10.0',
  openingPrimeLicenceInd: ind,
  openingId: '42',
  revisionCount: id + 1,
  blkForestFileId: '',
  blkCutPermitId: '',
  blockStatusSt: 'HB',
});

const data = (rows: TenureRow[]): MultiTenure => ({ openingId: 42, rows });

const ALL = [SCREEN, SAVE, CANCEL, UPDATE, DELETE];
const KEY_CHECK = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

function renderScreen(actions: string[] = ALL, t: Tombstone = tombstone()) {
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
    tombstone: t,
    loading: false,
    failure: null,
    tab: undefined,
    editEnabled: t.editEnabled,
    saveEnabled: (a: string) => actions.includes(a) && t.editEnabled,
    keyCheck: () => KEY_CHECK,
    reload,
  } as unknown as OpeningContextShape;
  render(
    <MeContext value={me}>
      <NotificationProvider>
        <UnsavedChangesProvider>
          <OpeningContext value={opening}>
            <MultiTenureScreen />
          </OpeningContext>
        </UnsavedChangesProvider>
      </NotificationProvider>
    </MeContext>,
  );
  return { reload };
}

/** A button of the screen itself (the unsaved-changes modal lives outside it). */
const btn = (name: string) =>
  within(document.querySelector('.multi-tenure') as HTMLElement).getByRole('button', { name });

describe('RESULTS305 Multi-Tenure', () => {
  beforeEach(() => {
    getTenures.mockReset();
    saveTenure.mockReset();
    deleteTenure.mockReset();
  });

  it('lists the tenures, 4 per page, with the VCR navigator', async () => {
    getTenures.mockResolvedValue(
      data([1, 2, 3, 4, 5].map((i) => row(i, `A${i}`, `B${i}`, i === 1 ? 'Yes' : 'No'))),
    );
    renderScreen();
    expect(await screen.findByText('A1')).toBeInTheDocument();
    expect(getTenures).toHaveBeenCalledWith(42);
    expect(screen.getByText('rows returned').textContent).toContain('5');
    expect(screen.queryByText('A5')).not.toBeInTheDocument();
    expect(screen.getByText('Page 1 of 2')).toBeInTheDocument();
    await userEvent.click(btn('>|'));
    expect(screen.getByText('A5')).toBeInTheDocument();
    expect(screen.queryByText('A1')).not.toBeInTheDocument();
    await userEvent.click(btn('|<'));
    expect(screen.getByText('A1')).toBeInTheDocument();
  });

  it('shows the empty state and defaults Primary Licence to Yes', async () => {
    getTenures.mockResolvedValue(data([]));
    renderScreen();
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(screen.getByLabelText('Yes')).toBeChecked();
  });

  it('adds a tenure and shows "Save successful."', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes')]));
    saveTenure.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes'), row(2, 'A2', 'B2', 'No')]));
    const { reload } = renderScreen();
    await screen.findByText('A1');
    await userEvent.type(screen.getByLabelText('Licence Number'), 'a2');
    await userEvent.type(screen.getByLabelText('Cut Block'), 'b2');
    await userEvent.click(screen.getByLabelText('No'));
    await userEvent.click(btn('Save'));
    expect(await screen.findByText(SAVE_SUCCESS)).toBeInTheDocument();
    expect(saveTenure).toHaveBeenCalledWith(42, {
      keyCheck: KEY_CHECK,
      cutBlockOpenAdminId: null,
      revisionCount: null,
      forestFileId: 'a2',
      cuttingPermitId: '',
      cutBlockId: 'b2',
      timberMark: '',
      primeLicenceInd: 'No',
    });
    expect(screen.getByText('A2')).toBeInTheDocument();
    expect(screen.getByLabelText('Licence Number')).toHaveValue('');
    expect(reload).toHaveBeenCalled();
  });

  it('keeps the edit area and shows the legacy messages when the save is refused', async () => {
    getTenures.mockResolvedValue(data([]));
    saveTenure.mockRejectedValue(
      new ApiRuleFailure(
        'License Number is mandatory.',
        [
          {
            key: 'sil.error.usr.required',
            severity: 'ERROR',
            field: 'forestFileId',
            message: 'License Number is mandatory.',
          },
        ],
        422,
      ),
    );
    renderScreen();
    await screen.findByText('No records found');
    await userEvent.type(screen.getByLabelText('Cut Block'), 'B9');
    await userEvent.click(btn('Save'));
    expect(await screen.findAllByText('License Number is mandatory.')).not.toHaveLength(0);
    expect(screen.getByLabelText('Cut Block')).toHaveValue('B9');
  });

  it('Update loads a row with its tenure read-only and Save changes the prime licence', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes'), row(2, 'A2', 'B2', 'No')]));
    saveTenure.mockResolvedValue(data([row(1, 'A1', 'B1', 'No'), row(2, 'A2', 'B2', 'Yes')]));
    renderScreen();
    await screen.findByText('A2');
    const second = screen.getByText('A2').closest('tr') as HTMLElement;
    await userEvent.click(within(second).getByRole('button', { name: 'Update' }));
    expect(screen.getByLabelText('Licence Number')).toHaveValue('A2');
    expect(screen.getByLabelText('Licence Number')).toBeDisabled();
    expect(screen.getByLabelText('Timber Mark')).toBeDisabled();
    expect(screen.getByLabelText('No')).toBeChecked();
    await userEvent.click(screen.getByLabelText('Yes'));
    await userEvent.click(btn('Save'));
    await screen.findByText(SAVE_SUCCESS);
    expect(saveTenure).toHaveBeenCalledWith(
      42,
      expect.objectContaining({ cutBlockOpenAdminId: 2, revisionCount: 3, primeLicenceInd: 'Yes' }),
    );
  });

  it('Cancel clears the edit area', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes')]));
    renderScreen();
    await screen.findByText('A1');
    await userEvent.click(btn('Update'));
    expect(screen.getByLabelText('Licence Number')).toHaveValue('A1');
    await userEvent.click(btn('Cancel'));
    expect(screen.getByLabelText('Licence Number')).toHaveValue('');
    expect(screen.getByLabelText('Licence Number')).toBeEnabled();
    expect(screen.getByLabelText('No')).toBeChecked();
  });

  it('Delete asks first, sends the row values and shows "Delete successful."', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes'), row(2, 'A2', '', 'No')]));
    deleteTenure.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes')]));
    renderScreen();
    await screen.findByText('A2');
    const second = screen.getByText('A2').closest('tr') as HTMLElement;
    await userEvent.click(within(second).getByRole('button', { name: 'Delete' }));
    expect(screen.getByText(CONFIRM_DELETE)).toBeInTheDocument();
    const dialog = screen.getByText(CONFIRM_DELETE).closest('[role="dialog"]') as HTMLElement;
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    expect(await screen.findByText(DELETE_SUCCESS)).toBeInTheDocument();
    expect(deleteTenure).toHaveBeenCalledWith(42, 2, {
      keyCheck: KEY_CHECK,
      revisionCount: 3,
      forestFileId: 'A2',
      cuttingPermitId: '',
      cutBlockId: '',
      timberMark: 'TM1',
      primeLicenceInd: 'No',
    });
    await waitFor(() => expect(screen.queryByText('A2')).not.toBeInTheDocument());
  });

  it('buttons are off for a retired or amalgamated opening', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes')]));
    renderScreen(ALL, tombstone('RET'));
    await screen.findByText('A1');
    for (const name of ['Save', 'Cancel', 'Update', 'Delete']) expect(btn(name)).toBeDisabled();
  });

  it('buttons are off without opening edit security or the Save action (view-only)', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes')]));
    renderScreen(ALL, tombstone('APP', false));
    await screen.findByText('A1');
    expect(btn('Save')).toBeDisabled();
    expect(btn('Delete')).toBeDisabled();
  });

  it('view-only users see the list with every button disabled', async () => {
    getTenures.mockResolvedValue(data([row(1, 'A1', 'B1', 'Yes')]));
    renderScreen([SCREEN]);
    await screen.findByText('A1');
    for (const name of ['Save', 'Cancel', 'Update', 'Delete']) expect(btn(name)).toBeDisabled();
  });

  it('shows a load failure', async () => {
    getTenures.mockRejectedValue(new ApiRuleFailure('You are not authorized.', [], 422));
    renderScreen();
    expect(await screen.findByText('You are not authorized.')).toBeInTheDocument();
  });
});
