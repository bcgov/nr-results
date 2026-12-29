import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createRef, useState, type FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationContext } from '@/context/notification/NotificationContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { EMPTY_KEYS, type Tombstone, type TombstoneKeyCheck } from '@/services/openingTombstone';

import {
  DELETE_ACTION,
  deleteAllowed,
  deleteConfirmBody,
  DeleteOpeningModal,
} from './DeleteOpeningButton';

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
const onClose = vi.fn();
const onRefused = vi.fn();

function renderModal(opts: { open?: boolean; tombstone?: Tombstone | null } = {}) {
  const triggerRef = createRef<HTMLButtonElement>();
  const meCtx: MeContextShape = {
    me: me(['RESULTS_APPROVAL']),
    isLoading: false,
    error: null,
    can: (a) => a === DELETE_ACTION,
    reload: () => undefined,
  };
  const tombstone = opts.tombstone === undefined ? TOMBSTONE : opts.tombstone;
  const opening = {
    openingId: 42,
    tombstone,
    keyCheck: () => KEY_CHECK,
  } as unknown as OpeningContextShape;
  const Harness: FC = () => {
    const [open, setOpen] = useState(opts.open ?? true);
    return (
      <DeleteOpeningModal
        open={open}
        onClose={() => {
          onClose();
          setOpen(false);
        }}
        onRefused={onRefused}
        triggerRef={triggerRef}
      />
    );
  };
  render(
    <MemoryRouter initialEntries={['/openings/42/inquiry']}>
      <MeContext value={meCtx}>
        <NotificationContext value={{ display, clear: vi.fn(), clearStale: vi.fn() }}>
          <OpeningContext value={opening}>
            <button ref={triggerRef} type="button">
              Trigger
            </button>
            <Routes>
              <Route path="/openings/42/inquiry" element={<Harness />} />
              <Route path="/search/openings" element={<Where />} />
            </Routes>
          </OpeningContext>
        </NotificationContext>
      </MeContext>
    </MemoryRouter>,
  );
  return { triggerRef };
}

describe('deleteAllowed (RESULTS301 S11 rule)', () => {
  const can = () => true;

  it('allows an approver of the opening district', () => {
    expect(deleteAllowed(TOMBSTONE, me(['RESULTS_APPROVAL']), can)).toBe(true);
  });

  it('allows a system admin on any opening and any status except RET/AMG', () => {
    expect(
      deleteAllowed(
        { ...TOMBSTONE, openingStatusCode: 'DFT' },
        me(['RESULTS_SYSTEM_ADMIN'], null),
        can,
      ),
    ).toBe(true);
  });

  it('denies an approver of another district (even when also system admin)', () => {
    expect(
      deleteAllowed(TOMBSTONE, me(['RESULTS_SYSTEM_ADMIN', 'RESULTS_APPROVAL'], 1900), can),
    ).toBe(false);
  });

  it.each(['RET', 'AMG'])('denies status %s', (status) => {
    expect(
      deleteAllowed({ ...TOMBSTONE, openingStatusCode: status }, me(['RESULTS_SYSTEM_ADMIN']), can),
    ).toBe(false);
  });

  it('denies without the WebADE action, without the roles, or without an opening', () => {
    expect(deleteAllowed(TOMBSTONE, me(['RESULTS_APPROVAL']), () => false)).toBe(false);
    expect(deleteAllowed(TOMBSTONE, me(['RESULTS_UPDATE']), can)).toBe(false);
    expect(deleteAllowed(null, me(['RESULTS_SYSTEM_ADMIN']), can)).toBe(false);
  });
});

describe('DeleteOpeningModal (Inquiry-07)', () => {
  beforeEach(() => {
    deleteOpening.mockReset();
    display.mockReset();
    onClose.mockReset();
    onRefused.mockReset();
  });

  it('shows the rev. 4 handoff wording, focuses Cancel on open, and returns focus on Cancel', async () => {
    const { triggerRef } = renderModal();
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Opening 42')).toBeInTheDocument();
    expect(within(dialog).getByText('Delete this opening?')).toBeInTheDocument();
    expect(within(dialog).getByText(deleteConfirmBody(42))).toBeInTheDocument();

    const cancel = within(dialog).getByRole('button', { name: 'Cancel' });
    await waitFor(() => expect(cancel).toHaveFocus());

    await userEvent.click(cancel);
    expect(onClose).toHaveBeenCalled();
    expect(deleteOpening).not.toHaveBeenCalled();
    await waitFor(() => expect(triggerRef.current).toHaveFocus());
  });

  it('deletes with key check and revision, closes modal, navigates to /search/openings and shows toast', async () => {
    deleteOpening.mockResolvedValue(undefined);
    renderModal();
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete opening' }));
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/search/openings'));
    expect(deleteOpening).toHaveBeenCalledWith(42, { keyCheck: KEY_CHECK, revisionCount: 7 });
    expect(onClose).toHaveBeenCalled();
    expect(display).toHaveBeenCalledWith(
      expect.objectContaining({ kind: 'success', title: 'Opening 42 deleted.' }),
    );
  });

  it('closes modal and calls onRefused without firing a toast when backend rejects delete', async () => {
    const err = new Error('Opening cannot be deleted because there are active Forest Covers.');
    deleteOpening.mockRejectedValue(err);
    renderModal();
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete opening' }));
    await waitFor(() => expect(onRefused).toHaveBeenCalledWith(err, 42));
    expect(onClose).toHaveBeenCalled();
    expect(display).not.toHaveBeenCalled();
    expect(screen.queryByTestId('where')).not.toBeInTheDocument();
  });
});
