import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationContext } from '@/context/notification/NotificationContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone, type TombstoneKeyCheck } from '@/services/openingTombstone';

import DeleteOpeningButton, { DELETE_ACTION } from './DeleteOpeningButton';

const deleteOpening = vi.fn();

vi.mock('@/services/openingDelete', () => ({
  deleteOpening: (...a: unknown[]) => deleteOpening(...a),
}));

const TOMBSTONE: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42', orgUnitNo: '1817' },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '',
  forestCoverArea: '',
  openingGrossArea: '',
  openCategoryCode: 'FTML',
  openingRevisionCount: 7,
  editEnabled: false,
  canUpdate: true,
};

const KEY_CHECK: TombstoneKeyCheck = {
  openingId: 42,
  loaded: TOMBSTONE.keys,
  current: TOMBSTONE.keys,
};

const me = (roles: string[], orgUnitNo: number | null = 1817): Me => ({
  userId: 'IDIR\\X',
  displayName: 'X',
  identityProvider: 'IDIR',
  effectiveRole: roles[0] ?? null,
  roles,
  ministry: true,
  orgUnitNo,
  orgLevel: 'D',
  clientNumber: '',
  clientNumbers: [],
  actions: [],
});

const Where: FC = () => <div data-testid="where">{useLocation().pathname}</div>;

const display = vi.fn();

function renderButton(opts: { user: Me; actions?: string[]; tombstone?: Tombstone | null }) {
  const actions = opts.actions ?? [DELETE_ACTION];
  const meCtx: MeContextShape = {
    me: opts.user,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  const tombstone = opts.tombstone === undefined ? TOMBSTONE : opts.tombstone;
  const opening = {
    openingId: 42,
    tombstone,
    keyCheck: () => KEY_CHECK,
  } as unknown as OpeningContextShape;
  return render(
    <MemoryRouter initialEntries={['/openings/42/inquiry']}>
      <MeContext value={meCtx}>
        <NotificationContext value={{ display, clear: vi.fn(), clearStale: vi.fn() }}>
          <OpeningContext value={opening}>
            <Routes>
              <Route path="/openings/42/inquiry" element={<DeleteOpeningButton />} />
              <Route path="/openings" element={<Where />} />
            </Routes>
          </OpeningContext>
        </NotificationContext>
      </MeContext>
    </MemoryRouter>,
  );
}

const deleteButton = () => screen.getByRole('button', { name: /^delete$/i });

describe('DeleteOpeningButton (RESULTS301 Delete)', () => {
  beforeEach(() => {
    deleteOpening.mockReset();
    display.mockReset();
  });

  it('is enabled for an approver of the opening district', () => {
    renderButton({ user: me(['RESULTS_APPROVAL']) });
    expect(deleteButton()).toBeEnabled();
  });

  it('is enabled for a system admin on any opening and any status but RET/AMG', () => {
    renderButton({
      user: me(['RESULTS_SYSTEM_ADMIN'], null),
      tombstone: { ...TOMBSTONE, openingStatusCode: 'DFT' },
    });
    expect(deleteButton()).toBeEnabled();
  });

  it('is disabled for an approver of another district (even when also system admin)', () => {
    renderButton({ user: me(['RESULTS_SYSTEM_ADMIN', 'RESULTS_APPROVAL'], 1900) });
    expect(deleteButton()).toBeDisabled();
  });

  it.each(['RET', 'AMG'])('is disabled for status %s', (status) => {
    renderButton({
      user: me(['RESULTS_SYSTEM_ADMIN']),
      tombstone: { ...TOMBSTONE, openingStatusCode: status },
    });
    expect(deleteButton()).toBeDisabled();
  });

  it('is disabled without the WebADE action, without the roles, or without an opening', () => {
    const { unmount } = renderButton({ user: me(['RESULTS_APPROVAL']), actions: [] });
    expect(deleteButton()).toBeDisabled();
    unmount();
    const second = renderButton({ user: me(['RESULTS_UPDATE']) });
    expect(deleteButton()).toBeDisabled();
    second.unmount();
    renderButton({ user: me(['RESULTS_SYSTEM_ADMIN']), tombstone: null });
    expect(deleteButton()).toBeDisabled();
  });

  it('asks the legacy question and does nothing on Cancel', async () => {
    renderButton({ user: me(['RESULTS_APPROVAL']) });
    await userEvent.click(deleteButton());
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Are you sure you want to delete?')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    expect(deleteOpening).not.toHaveBeenCalled();
  });

  it('deletes with the key check and revision, then shows "Delete successful." on /openings', async () => {
    deleteOpening.mockResolvedValue(undefined);
    renderButton({ user: me(['RESULTS_APPROVAL']) });
    await userEvent.click(deleteButton());
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/openings'));
    expect(deleteOpening).toHaveBeenCalledWith(42, { keyCheck: KEY_CHECK, revisionCount: 7 });
    expect(display).toHaveBeenCalledWith(
      expect.objectContaining({ kind: 'success', title: 'Delete successful.' }),
    );
  });

  it('shows the legacy rule messages and stays on the opening when the delete is refused', async () => {
    deleteOpening.mockRejectedValue(
      new ApiRuleFailure(
        'Opening cannot be deleted because there are active Forest Covers.',
        [
          {
            key: 'results.web.error.opening.delete',
            severity: 'ERROR',
            message: 'Opening cannot be deleted because there are active Forest Covers.',
          },
          {
            key: 'results.web.error.opening.delete',
            severity: 'ERROR',
            message: 'Opening cannot be deleted because there are active Milestones.',
          },
        ],
        422,
      ),
    );
    renderButton({ user: me(['RESULTS_APPROVAL']) });
    await userEvent.click(deleteButton());
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    expect(
      await within(dialog).findByText(
        'Opening cannot be deleted because there are active Forest Covers.',
      ),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByText('Opening cannot be deleted because there are active Milestones.'),
    ).toBeInTheDocument();
    expect(screen.queryByTestId('where')).not.toBeInTheDocument();
    expect(display).not.toHaveBeenCalled();
  });
});
